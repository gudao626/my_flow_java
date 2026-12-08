package com.myflow;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.myflow.common.*;
import com.myflow.exception.BusinessException;
import com.myflow.exception.BusinessException.Kind;
import com.myflow.llm.ChatModel;
import com.myflow.review.ReviewAnalyzer;

import jakarta.validation.Validation;

import org.junit.jupiter.api.*;

class ReviewValidationTest {
    private static jakarta.validation.ValidatorFactory factory;
    private ReviewAnalyzer service;

    @BeforeAll
    static void open() {
        factory = Validation.buildDefaultValidatorFactory();
    }

    @AfterAll
    static void close() {
        factory.close();
    }

    @BeforeEach
    void setup() {
        service = new ReviewAnalyzer(null, factory.getValidator());
    }

    private ObjectNode report() {
        ObjectNode report = Jsons.obj().put("summary", "需要人工核验的动态执行风险");
        report.putArray("findings")
                .add(
                        Jsons.obj()
                                .put("severity", "high")
                                .put("filename", "app.java")
                                .put("title", "核实输入信任边界")
                                .put("explanation", "需要判断是否接受不可信输入")
                                .put("evidence", "eval(input)")
                                .put("suggestion", "避免执行不可信字符串"));
        return report;
    }

    @Test
    void exactEvidenceIsAccepted() {
        Assertions.assertEquals(
                1,
                service.validateReport(report().toString(), FlowApiTest.context())
                        .getFindings()
                        .size());
    }

    @Test
    void fabricatedCodeIsRejected() {
        ObjectNode report = report();
        ((ObjectNode) report.path("findings").get(0)).put("evidence", "invented()");
        Assertions.assertThrows(
                BusinessException.class,
                () -> service.validateReport(report.toString(), FlowApiTest.context()));
    }

    @Test
    void codeContextCannotReplacePatchEvidence() {
        var context = FlowApiTest.context();
        var extra = Jsons.obj();
        var item = Jsons.obj().put("filename", "app.java");
        item.putArray("lines").add(Jsons.obj().put("text", "dangerousCall()"));
        extra.putArray("items").add(item);
        context.set("code_context", extra);
        var output = report();
        ((ObjectNode) output.path("findings").get(0)).put("evidence", "dangerousCall()");
        Assertions.assertThrows(BusinessException.class,
                () -> service.validateReport(output.toString(), context));
    }

    @Test
    void wrongFileAndInvalidSeverityAreRejected() {
        for (String key : new String[] {"filename", "severity"}) {
            ObjectNode report = report();
            ((ObjectNode) report.path("findings").get(0)).put(key, "not-valid");
            Assertions.assertThrows(
                    BusinessException.class,
                    () -> service.validateReport(report.toString(), FlowApiTest.context()));
        }
    }

    @Test
    void extraFieldsAndTrailingJsonAreRejected() {
        ObjectNode report = report().put("merge_readiness", "approved");
        Assertions.assertThrows(
                BusinessException.class,
                () -> service.validateReport(report.toString(), FlowApiTest.context()));
        Assertions.assertThrows(
                BusinessException.class,
                () -> service.validateReport(report().toString() + " {}", FlowApiTest.context()));
    }

    @Test
    void repeatedInvalidModelOutputGetsTypedFailureAfterOneCorrection() {
        ChatModel model = mock(ChatModel.class);
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(Jsons.obj().put("content", "not-json"));
        var analyzer = new ReviewAnalyzer(model, factory.getValidator());
        var failure =
                Assertions.assertThrows(
                        BusinessException.class, () -> analyzer.analyze(FlowApiTest.context()));
        Assertions.assertEquals(Kind.MODEL_OUTPUT_INVALID, failure.getKind());
        verify(model, times(2)).complete(any(), any(), anyBoolean());
    }
}
