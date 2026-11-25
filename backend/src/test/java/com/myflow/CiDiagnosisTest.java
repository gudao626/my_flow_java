package com.myflow;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.myflow.common.Jsons;
import com.myflow.dto.CiDiagnosisDTO;
import com.myflow.exception.BusinessException;
import com.myflow.github.CiEvidenceCollector;
import com.myflow.llm.ChatModel;
import com.myflow.service.impl.CiDiagnosisServiceImpl;
import com.myflow.vo.CiEvidenceVO;

import jakarta.validation.Validation;

import org.junit.jupiter.api.*;

class CiDiagnosisTest {
    private static jakarta.validation.ValidatorFactory factory;
    private final CiEvidenceCollector collector = mock(CiEvidenceCollector.class);
    private final ChatModel model = mock(ChatModel.class);

    @BeforeAll
    static void open() {
        factory = Validation.buildDefaultValidatorFactory();
    }

    @AfterAll
    static void close() {
        factory.close();
    }

    private CiDiagnosisServiceImpl service() {
        return new CiDiagnosisServiceImpl(collector, model, factory.getValidator());
    }

    private CiEvidenceVO evidence() {
        var evidence = new CiEvidenceVO();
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
}
