package com.myflow;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.myflow.common.Jsons;
import com.myflow.dto.CiDiagnosisDTO;
import com.myflow.entity.CiDiagnosisRecord;
import com.myflow.exception.BusinessException;
import com.myflow.github.CiEvidenceCollector;
import com.myflow.llm.ChatModel;
import com.myflow.mapper.CiDiagnosisRecordMapper;
import com.myflow.service.impl.CiDiagnosisServiceImpl;
import com.myflow.vo.CiEvidenceVO;

import jakarta.validation.Validation;

import org.junit.jupiter.api.*;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;

class CiDiagnosisTest {
    private static jakarta.validation.ValidatorFactory factory;
    private final CiEvidenceCollector collector = mock(CiEvidenceCollector.class);
    private final ChatModel model = mock(ChatModel.class);
    private final CiDiagnosisRecordMapper records = mock(CiDiagnosisRecordMapper.class);

    @BeforeAll
    static void open() {
        factory = Validation.buildDefaultValidatorFactory();
    }

    @AfterAll
    static void close() {
        factory.close();
    }

    private CiDiagnosisServiceImpl service() {
        var service = new CiDiagnosisServiceImpl(collector, model, factory.getValidator());
        ReflectionTestUtils.setField(service, "baseMapper", records);
        return service;
    }

    @BeforeEach
    void allowSaving() {
        when(records.insert(any(CiDiagnosisRecord.class))).thenReturn(1);
    }

    private CiEvidenceVO evidence() {
        var evidence = new CiEvidenceVO();
        evidence.setSourceUrl("https://github.com/o/r/actions/runs/123/job/456");
        evidence.setLogStatus("available");
        var excerpt = new CiEvidenceVO.Excerpt();
        excerpt.setId("E1");
        excerpt.setStartLine(1);
        excerpt.setText("[ERROR] cannot find symbol: UserService");
        evidence.getExcerpts().add(excerpt);
        return evidence;
    }

    @Test
    void unsupportedEvidenceAndFieldsAreRejected() {
        String invalid =
                "{\"summary\":\"失败\",\"hypotheses\":[{\"cause\":\"编译失败\",\"evidence_id\":\"E1\",\"evidence_quote\":\"invented"
                    + " error\",\"suggestion\":\"检查类名\"}]}";
        Assertions.assertThrows(
                BusinessException.class, () -> service().validateAnalysis(invalid, evidence()));
        Assertions.assertThrows(
                BusinessException.class, () -> service().validateAnalysis("not-json", evidence()));
    }

    @Test
    void validDiagnosisUsesRealEvidenceAndRecoversOnce() {
        when(collector.collect(anyString())).thenReturn(evidence());
        String valid =
                "{\"summary\":\"编译缺少符号，需要核实引用\",\"hypotheses\":[{\"cause\":\"符号不可解析\",\"evidence_id\":\"E1\",\"evidence_quote\":\"cannot"
                    + " find symbol\",\"suggestion\":\"核实类名、import 和模块依赖\"}]}";
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(
                        Jsons.obj().put("content", "invalid"), Jsons.obj().put("content", valid));
        var request = new CiDiagnosisDTO();
        request.setJobUrl("https://github.com/o/r/actions/runs/123/job/456");
        var result = service().diagnose(request);
        Assertions.assertEquals("analyzed", result.getDiagnosisStatus());
        Assertions.assertEquals(2, result.getModelCalls());
        Assertions.assertEquals("E1", result.getHypotheses().get(0).getEvidenceId());
        Assertions.assertTrue(result.isReportSaved());
        verify(records, times(1)).insert(any(CiDiagnosisRecord.class));
    }

    @Test
    void missingLogsNeverCallModel() {
        var evidence = new CiEvidenceVO();
        evidence.setLogStatus("unavailable");
        when(collector.collect(anyString())).thenReturn(evidence);
        var request = new CiDiagnosisDTO();
        request.setJobUrl("https://github.com/o/r/actions/runs/123/job/456");
        Assertions.assertEquals(
                "insufficient_evidence", service().diagnose(request).getDiagnosisStatus());
        verifyNoInteractions(model);
    }

    @Test
    void storageFailurePreservesAnalysisAndNeverRepeatsModel() {
        when(collector.collect(anyString())).thenReturn(evidence());
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(
                        Jsons.obj()
                                .put(
                                        "content",
                                        "{\"summary\":\"编译失败\",\"hypotheses\":[{\"cause\":\"符号未解析\",\"evidence_id\":\"E1\",\"evidence_quote\":\"cannot"
                                            + " find symbol\",\"suggestion\":\"检查导入和类定义\"}]}"));
        when(records.insert(any(CiDiagnosisRecord.class)))
                .thenThrow(new DataAccessResourceFailureException("storage unavailable"));
        var request = new CiDiagnosisDTO();
        request.setJobUrl("https://github.com/o/r/actions/runs/123/job/456");
        var report = service().diagnose(request);
        Assertions.assertEquals("analyzed", report.getDiagnosisStatus());
        Assertions.assertFalse(report.isReportSaved());
        Assertions.assertFalse(report.getWarnings().isEmpty());
        Assertions.assertEquals(1, report.getHypotheses().size());
        verify(model, times(1)).complete(any(), any(), anyBoolean());
        verify(collector, times(1)).collect(anyString());
        verify(records, times(1)).insert(any(CiDiagnosisRecord.class));
    }

    @Test
    void nonFailedJobIsAlsoSavedWithoutCallingModel() {
        var evidence = new CiEvidenceVO();
        evidence.setSourceUrl("https://github.com/o/r/actions/runs/123/job/456");
        when(collector.collect(anyString())).thenReturn(evidence);
        var request = new CiDiagnosisDTO();
        request.setJobUrl(evidence.getSourceUrl());
        var report = service().diagnose(request);
        Assertions.assertEquals("not_failed", report.getDiagnosisStatus());
        Assertions.assertTrue(report.isReportSaved());
        verifyNoInteractions(model);
        verify(records).insert(any(CiDiagnosisRecord.class));
    }

    @Test
    void invalidAnalysisAfterCorrectionIsNotSavedAsAReport() {
        when(collector.collect(anyString())).thenReturn(evidence());
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(Jsons.obj().put("content", "not-json"));
        var request = new CiDiagnosisDTO();
        request.setJobUrl("https://github.com/o/r/actions/runs/123/job/456");
        Assertions.assertThrows(BusinessException.class, () -> service().diagnose(request));
        verify(model, times(2)).complete(any(), any(), anyBoolean());
        verify(records, never()).insert(any(CiDiagnosisRecord.class));
    }
}
