package com.myflow;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.myflow.agent.CollaborationGraph;
import com.myflow.dto.WorkflowRequestDTO;
import com.myflow.exception.BusinessException;
import com.myflow.exception.BusinessException.Kind;
import com.myflow.github.CiEvidenceCollector;
import com.myflow.service.*;
import com.myflow.vo.*;

import org.junit.jupiter.api.*;

import java.util.List;

class CollaborationGraphTest {
    private final IReviewService reviews = mock(IReviewService.class);
    private final IIssueTriageService issues = mock(IIssueTriageService.class);
    private final ICiDiagnosisService diagnoses = mock(ICiDiagnosisService.class);
    private final CiEvidenceCollector collector = mock(CiEvidenceCollector.class);

    private CollaborationGraph graph() throws Exception {
        return new CollaborationGraph(reviews, issues, diagnoses, collector);
    }

    private WorkflowRequestDTO request() {
        var q = new WorkflowRequestDTO();
        q.setPrUrl("https://github.com/o/r/pull/1");
        q.setJobUrl("https://github.com/o/r/actions/runs/2/job/3");
        return q;
    }

    private ReviewReportVO review() {
        var r = new ReviewReportVO();
        r.setHeadSha("a".repeat(40));
        r.setCiAssessment("observed_success");
        r.setModelCalls(1);
        r.setReportSaved(true);
        return r;
    }

    private CiEvidenceVO evidence(String sha) {
        var e = new CiEvidenceVO();
        e.setHeadSha(sha);
        e.setStatus("completed");
        e.setConclusion("success");
        e.setLogStatus("not_requested");
        return e;
    }

    @Test
    void actualGraphRunsAllNodesAndChecksMatchingVersions() throws Exception {
        when(reviews.createReview(any())).thenReturn(review());
        var e = evidence("a".repeat(40));
        when(collector.collect(anyString())).thenReturn(e);
        var ci = new CiDiagnosisVO();
        ci.setEvidence(e);
        ci.setDiagnosisStatus("not_failed");
        ci.setReportSaved(true);
        when(diagnoses.diagnoseEvidence(any())).thenReturn(ci);
        var result = graph().run(request());
        Assertions.assertEquals(
                List.of("planner", "pr_agent", "ci_agent", "observer"),
                result.getSteps().stream().map(WorkflowReportVO.Step::getNode).toList());
        Assertions.assertEquals("matched", result.getVersionAssessment());
        Assertions.assertEquals("ready_for_human_review", result.getStatus());
        Assertions.assertEquals("not_assessed", result.getMergeReadiness());
        Assertions.assertEquals("pr_ci", result.getPlannerMode());
        Assertions.assertEquals(List.of("pr_agent", "ci_agent", "observer"), result.getPlannedNodes());
        Assertions.assertEquals(1, result.getModelCalls());
        verify(collector, times(1)).collect(anyString());
        verify(diagnoses, times(1)).diagnoseEvidence(any());
    }

    @Test
    void mismatchDoesNotCallCiAnalysis() throws Exception {
        when(reviews.createReview(any())).thenReturn(review());
        when(collector.collect(anyString())).thenReturn(evidence("b".repeat(40)));
        var result = graph().run(request());
        Assertions.assertEquals("evidence_mismatch", result.getStatus());
        Assertions.assertNull(result.getCi());
        Assertions.assertNotNull(result.getCiEvidence());
        verifyNoInteractions(diagnoses);
    }

    @Test
    void prFailureRoutesDirectlyToObserverWithoutCiOrLeakingMessage() throws Exception {
        when(reviews.createReview(any()))
                .thenThrow(new BusinessException(502, "private upstream details"));
        var result = graph().run(request());
        Assertions.assertEquals("partial", result.getStatus());
        Assertions.assertEquals("skipped", result.getSteps().get(2).getStatus());
        Assertions.assertEquals(502, result.getSteps().get(1).getErrorCode());
        Assertions.assertEquals("unclassified", result.getSteps().get(1).getErrorKind());
        Assertions.assertFalse(
                com.myflow.common.Jsons.write(result).contains("private upstream details"));
        verifyNoInteractions(collector, diagnoses);
    }

    @Test
    void typedModelFailurePersistsSafeDiagnosisAndSkipsCi() throws Exception {
        when(reviews.createReview(any()))
                .thenThrow(new BusinessException(502, Kind.MODEL_OUTPUT_INVALID, "secret-token"));
        var result = graph().run(request());
        Assertions.assertEquals("partial", result.getStatus());
        Assertions.assertEquals("model_output_invalid", result.getSteps().get(1).getErrorKind());
        Assertions.assertTrue(
                com.myflow.common.Jsons.write(result)
                        .contains("\"error_kind\":\"model_output_invalid\""));
        Assertions.assertTrue(result.getSteps().get(1).getMessage().contains("校验"));
        Assertions.assertEquals("skipped", result.getSteps().get(2).getStatus());
        Assertions.assertFalse(com.myflow.common.Jsons.write(result).contains("secret-token"));
        verifyNoInteractions(collector, diagnoses);
    }

    @Test
    void ciFailureKeepsPrOutputAndEvidence() throws Exception {
        when(reviews.createReview(any())).thenReturn(review());
        when(collector.collect(anyString())).thenReturn(evidence("a".repeat(40)));
        when(diagnoses.diagnoseEvidence(any())).thenThrow(new BusinessException(504, "timeout"));
        var result = graph().run(request());
        Assertions.assertEquals("partial", result.getStatus());
        Assertions.assertNotNull(result.getReview());
        Assertions.assertNotNull(result.getCiEvidence());
    }

    @Test
    void unknownVersionDoesNotCallCiAnalysis() throws Exception {
        when(reviews.createReview(any())).thenReturn(review());
        when(collector.collect(anyString())).thenReturn(evidence(null));
        var result = graph().run(request());
        Assertions.assertEquals("needs_attention", result.getStatus());
        verifyNoInteractions(diagnoses);
    }

    @Test
    void rejectsDifferentRepositoriesBeforeExecutingGraph() throws Exception {
        var q = request();
        q.setJobUrl("https://github.com/o/other/actions/runs/2/job/3");
        Assertions.assertThrows(BusinessException.class, () -> graph().run(q));
        verifyNoInteractions(reviews, issues, collector, diagnoses);
    }

    @Test
    void optionalIssueRunsBeforePrAndAddsItsModelUsage() throws Exception {
        var q = request();
        q.setIssueUrl("https://github.com/o/r/issues/4");
        var issue = new IssueTriageVO();
        issue.setModelCalls(1);
        issue.setReportSaved(true);
        when(issues.triage(any())).thenReturn(issue);
        when(reviews.createReview(any())).thenReturn(review());
        var e = evidence("a".repeat(40));
        when(collector.collect(anyString())).thenReturn(e);
        var ci = new CiDiagnosisVO();
        ci.setEvidence(e);
        ci.setDiagnosisStatus("not_failed");
        ci.setReportSaved(true);
        when(diagnoses.diagnoseEvidence(any())).thenReturn(ci);
        var result = graph().run(q);
        Assertions.assertEquals(
                List.of("planner", "issue_agent", "pr_agent", "ci_agent", "observer"),
                result.getSteps().stream().map(WorkflowReportVO.Step::getNode).toList());
        Assertions.assertEquals("https://github.com/o/r/issues/4", result.getIssueUrl());
        Assertions.assertEquals(2, result.getModelCalls());
        Assertions.assertEquals("issue_pr_ci", result.getPlannerMode());
        Assertions.assertEquals(List.of("issue_agent", "pr_agent", "ci_agent", "observer"), result.getPlannedNodes());
        Assertions.assertTrue(result.getAttentionItems().stream().anyMatch(x -> x.contains("关联")));
    }

    @Test
    void issueFailureDoesNotBlockPrAndCi() throws Exception {
        var q = request();
        q.setIssueUrl("https://github.com/o/r/issues/4");
        when(issues.triage(any())).thenThrow(new BusinessException(502, "upstream private detail"));
        when(reviews.createReview(any())).thenReturn(review());
        when(collector.collect(anyString())).thenReturn(evidence("b".repeat(40)));
        var result = graph().run(q);
        Assertions.assertEquals("partial", result.getStatus());
        Assertions.assertNotNull(result.getReview());
        Assertions.assertEquals("failed", result.getSteps().get(1).getStatus());
        Assertions.assertFalse(
                com.myflow.common.Jsons.write(result).contains("upstream private detail"));
        verify(collector).collect(anyString());
    }

    @Test
    void rejectsIssueFromDifferentRepositoryBeforeAnyUpstreamCall() throws Exception {
        var q = request();
        q.setIssueUrl("https://github.com/o/other/issues/4");
        Assertions.assertThrows(BusinessException.class, () -> graph().run(q));
        verifyNoInteractions(reviews, issues, collector, diagnoses);
    }

    @Test
    void workflowStorageFailurePreservesResultWithoutRepeatingGraph() {
        var graph = mock(CollaborationGraph.class);
        var mapper = mock(com.myflow.mapper.WorkflowRecordMapper.class);
        var report = new WorkflowReportVO();
        report.setRunId(java.util.UUID.randomUUID());
        report.setStatus("partial");
        when(graph.run(any())).thenReturn(report);
        when(mapper.insert(any(com.myflow.entity.WorkflowRecord.class)))
                .thenThrow(
                        new org.springframework.dao.DataAccessResourceFailureException("offline"));
        var discovery = mock(com.myflow.github.CiJobDiscovery.class);
        var result =
                new com.myflow.service.impl.WorkflowServiceImpl(graph, discovery, mapper)
                        .run(request());
        Assertions.assertSame(report, result);
        Assertions.assertFalse(result.isReportSaved());
        Assertions.assertFalse(result.getWarnings().isEmpty());
        verify(graph, times(1)).run(any());
    }
}
