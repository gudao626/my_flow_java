package com.myflow;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.myflow.common.Jsons;
import com.myflow.dto.IssueTriageDTO;
import com.myflow.entity.IssueTriageRecord;
import com.myflow.exception.BusinessException;
import com.myflow.github.IssueEvidenceCollector;
import com.myflow.llm.ChatModel;
import com.myflow.mapper.IssueTriageRecordMapper;
import com.myflow.service.impl.IssueTriageServiceImpl;
import com.myflow.vo.IssueTriageVO;

import jakarta.validation.Validation;

import org.junit.jupiter.api.*;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;

class IssueTriageTest {
    private static jakarta.validation.ValidatorFactory factory;
    private final IssueEvidenceCollector collector = mock(IssueEvidenceCollector.class);
    private final ChatModel model = mock(ChatModel.class);
    private final IssueTriageRecordMapper records = mock(IssueTriageRecordMapper.class);

    @BeforeAll
    static void open() {
        factory = Validation.buildDefaultValidatorFactory();
    }

    @AfterAll
    static void close() {
        factory.close();
    }

    @BeforeEach
    void allowSaving() {
        when(records.insert(any(IssueTriageRecord.class))).thenReturn(1);
    }

    private IssueTriageServiceImpl service() {
        var service = new IssueTriageServiceImpl(collector, model, factory.getValidator());
        ReflectionTestUtils.setField(service, "baseMapper", records);
        return service;
    }

    static IssueTriageVO.Evidence evidence() {
        var evidence = new IssueTriageVO.Evidence();
        evidence.setSourceUrl("https://github.com/o/r/issues/12");
        evidence.setIssueNumber(12);
        evidence.setStatus("available");
        evidence.setTitle("Checkout fails with HTTP 500");
        evidence.setIssueUpdatedAt("2026-11-26T01:00:00Z");
        var source = new IssueTriageVO.Source();
        source.setId("E1");
        source.setKind("title");
        source.setText(evidence.getTitle());
        evidence.getSources().add(source);
        return evidence;
    }

    static ObjectNode analysis() {
        ObjectNode analysis = Jsons.obj().put("summary", "结算报错，影响范围与实现复杂度需要核实");
        for (String dimension : new String[] {"category", "priority", "complexity"}) {
            ObjectNode decision =
                    Jsons.obj()
                            .put("value", dimension.equals("category") ? "bug" : "unknown")
                            .put("explanation", "依据报错描述，未取得影响范围和仓库实现信息");
            decision.putArray("references")
                    .add(
                            Jsons.obj()
                                    .put("evidence_id", "E1")
                                    .put("evidence_quote", "Checkout fails with HTTP 500"));
            analysis.set(dimension, decision);
        }
        analysis.putArray("action_items").add("收集最小复现步骤");
        analysis.putArray("missing_information").add("影响多少用户，是否有替代路径？");
        return analysis;
    }

    private IssueTriageDTO request() {
        var request = new IssueTriageDTO();
        request.setIssueUrl(evidence().getSourceUrl());
        return request;
    }

    @Test
    void validAnalysisAllowsUnknownAndPreservesReferences() {
        var result = service().validateAnalysis(analysis().toString(), evidence());
        Assertions.assertEquals("bug", result.getCategory().getValue());
        Assertions.assertEquals("unknown", result.getPriority().getValue());
        Assertions.assertEquals(
                "E1", result.getComplexity().getReferences().get(0).getEvidenceId());
    }

    @Test
    void invalidValuesReferencesAndExtraFieldsAreRejected() {
        ObjectNode wrongValue = analysis();
        ((ObjectNode) wrongValue.get("priority")).put("value", "bug");
        ObjectNode wrongQuote = analysis();
        ((ObjectNode) wrongQuote.path("category").path("references").get(0))
                .put("evidence_quote", "invented quote");
        ObjectNode missingReference = analysis();
        ((ObjectNode) missingReference.get("complexity")).putArray("references");
        ObjectNode unknownField = analysis().put("report_saved", true);
        ObjectNode extraNestedField = analysis();
        ((ObjectNode) extraNestedField.get("category")).put("owner", "invented-person");
        for (ObjectNode invalid :
                new ObjectNode[] {
                    wrongValue, wrongQuote, missingReference, unknownField, extraNestedField
                })
            Assertions.assertThrows(
                    BusinessException.class,
                    () -> service().validateAnalysis(invalid.toString(), evidence()));
    }

    @Test
    void oneCorrectionUsesSameEvidenceAndSavesOnlyOnce() {
        when(collector.collect(anyString())).thenReturn(evidence());
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(
                        Jsons.obj().put("content", "invalid"),
                        Jsons.obj().put("content", analysis().toString()));
        var result = service().triage(request());
        Assertions.assertEquals(2, result.getModelCalls());
        Assertions.assertTrue(result.isReportSaved());
        verify(collector, times(1)).collect(anyString());
        verify(records, times(1)).insert(any(IssueTriageRecord.class));
    }

    @Test
    void insufficientEvidenceIsSavedWithoutCallingModel() {
        var evidence = evidence();
        evidence.getSources().clear();
        when(collector.collect(anyString())).thenReturn(evidence);
        var result = service().triage(request());
        Assertions.assertEquals("insufficient_evidence", result.getTriageStatus());
        Assertions.assertNull(result.getAnalysis());
        Assertions.assertTrue(result.isReportSaved());
        verifyNoInteractions(model);
    }

    @Test
    void storageFailureDoesNotDiscardAnalysisOrRepeatModel() {
        when(collector.collect(anyString())).thenReturn(evidence());
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(Jsons.obj().put("content", analysis().toString()));
        when(records.insert(any(IssueTriageRecord.class)))
                .thenThrow(new DataAccessResourceFailureException("offline"));
        var result = service().triage(request());
        Assertions.assertEquals("analyzed", result.getTriageStatus());
        Assertions.assertNotNull(result.getAnalysis());
        Assertions.assertFalse(result.isReportSaved());
        Assertions.assertFalse(result.getWarnings().isEmpty());
        verify(model, times(1)).complete(any(), any(), anyBoolean());
    }

    @Test
    void invalidOutputStopsAfterOneCorrectionWithoutSaving() {
        when(collector.collect(anyString())).thenReturn(evidence());
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(Jsons.obj().put("content", "invalid"));
        Assertions.assertThrows(BusinessException.class, () -> service().triage(request()));
        verify(model, times(2)).complete(any(), any(), anyBoolean());
        verify(records, never()).insert(any(IssueTriageRecord.class));
    }
}
