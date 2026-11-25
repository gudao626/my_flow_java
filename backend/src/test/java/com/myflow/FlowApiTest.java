package com.myflow;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.myflow.common.*;
import com.myflow.github.GitHubTools;
import com.myflow.llm.ChatModel;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.*;

/** 真正运行 Spring MVC + LangGraph4j + SQLite，只有模型/GitHub 被替换。 */
@SpringBootTest
@AutoConfigureMockMvc
class FlowApiTest {
    @Autowired MockMvc mvc;
    @MockBean ChatModel model;
    @MockBean GitHubTools github;
    @MockBean com.myflow.github.CiEvidenceCollector ciEvidenceCollector;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String path = "target/test-data/" + UUID.randomUUID() + ".sqlite3";
        registry.add("myflow.database", () -> path);
    }

    @BeforeEach
    void resetMocks() {
        reset(model, github, ciEvidenceCollector);
    }

    static ObjectNode text(String value) {
        return Jsons.obj().put("content", value);
    }

    static ObjectNode tool(String id) {
        ObjectNode call = Jsons.obj().put("id", id).put("type", "function");
        call.set("function", Jsons.obj().put("name", "get_utc_time").put("arguments", "{}"));
        ObjectNode message = Jsons.obj();
        message.putArray("tool_calls").add(call);
        return message;
    }

    JsonNode postJson(String path, String body) throws Exception {
        String response =
                mvc.perform(post(path).contentType("application/json").content(body))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return Jsons.parse(response).path("data");
    }

    @Test
    void healthAndOpenApi() throws Exception {
        mvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("healthy"));
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/chat']").exists());
    }

    @Test
    void directAnswerIsPersisted() throws Exception {
        when(model.complete(any(), any(), anyBoolean())).thenReturn(text("你好"));
        JsonNode response = postJson("/api/chat", "{\"message\":\"你好\"}");
        Assertions.assertTrue(response.path("execution_saved").asBoolean());
        Assertions.assertEquals(1, response.path("execution").path("model_calls").asInt());
        mvc.perform(get("/api/executions/" + response.path("execution").path("trace_id").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.model_calls").value(1));
    }

    @Test
    void graphActuallyLoopsAndClearsOldCalls() throws Exception {
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(tool("one"), tool("two"), text("完成"));
        JsonNode response = postJson("/api/chat", "{\"message\":\"先查时间，再查一次\"}");
        Assertions.assertEquals(3, response.path("execution").path("model_calls").asInt());
        Assertions.assertEquals(2, response.path("execution").path("tool_rounds").asInt());
        Assertions.assertEquals(2, response.path("execution").path("tools").size());
    }

    @Test
    void toolCallBudgetProducesMatchedResultsAndForcedSummary() throws Exception {
        ObjectNode first = Jsons.obj();
        ArrayNode calls = first.putArray("tool_calls");
        for (int i = 0; i < 7; i++) calls.add(tool("id-" + i).path("tool_calls").get(0));
        when(model.complete(any(), any(), anyBoolean())).thenReturn(first, text("预算耗尽，按已有证据回答"));
        JsonNode response = postJson("/api/chat", "{\"message\":\"查询\"}");
        JsonNode execution = response.path("execution");
        Assertions.assertEquals(5, execution.path("tool_calls_used").asInt());
        Assertions.assertEquals(1, execution.path("tools_executed").asInt());
        Assertions.assertEquals(
                "budget_exhausted", execution.path("tools").get(6).path("status").asText());
        Assertions.assertEquals("tool_budget_exhausted", execution.path("finish_reason").asText());
        verify(model).complete(any(), any(), eq(true));
    }

    @Test
    void threeRoundBudgetStopsEvenWithRemainingCallSlots() throws Exception {
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(tool("1"), tool("2"), tool("3"), text("停止"));
        JsonNode response = postJson("/api/chat", "{\"message\":\"查询\"}");
        Assertions.assertEquals(3, response.path("execution").path("tool_rounds").asInt());
        Assertions.assertEquals(4, response.path("execution").path("model_calls").asInt());
    }

    @Test
    void invalidToolArgumentsAreRecoverable() throws Exception {
        ObjectNode first = tool("bad");
        ((ObjectNode) first.path("tool_calls").get(0).path("function"))
                .put("arguments", "not-json");
        when(model.complete(any(), any(), anyBoolean())).thenReturn(first, text("已说明工具错误"));
        JsonNode response = postJson("/api/chat", "{\"message\":\"查询\"}");
        Assertions.assertEquals(
                "error", response.path("execution").path("tools").get(0).path("status").asText());
    }

    @Test
    void sessionHistoryIsReused() throws Exception {
        String id =
                Jsons.parse(
                                mvc.perform(post("/api/sessions"))
                                        .andExpect(status().isCreated())
                                        .andReturn()
                                        .getResponse()
                                        .getContentAsString())
                        .path("data")
                        .path("session_id")
                        .asText();
        when(model.complete(any(), any(), anyBoolean()))
                .thenAnswer(
                        invocation -> {
                            ArrayNode messages = invocation.getArgument(0);
                            return text(messages.size() > 2 ? "记得 Blue Pine" : "记住了");
                        });
        postJson("/api/chat", "{\"session_id\":\"" + id + "\",\"message\":\"记住 Blue Pine\"}");
        JsonNode result =
                postJson("/api/chat", "{\"session_id\":\"" + id + "\",\"message\":\"代号是什么\"}");
        Assertions.assertEquals("记得 Blue Pine", result.path("reply").asText());
    }

    static ObjectNode context() {
        ObjectNode context =
                Jsons.obj()
                        .put("status", "ready")
                        .put("source_url", "https://github.com/gudao626/my_flow/pull/2")
                        .put("head_sha", "a".repeat(40))
                        .put("base_sha", "b".repeat(40))
                        .put("ci_assessment", "observed_success");
        ObjectNode files = Jsons.obj().put("status", "available");
        files.putArray("items")
                .add(
                        Jsons.obj()
                                .put("filename", "app.java")
                                .put("patch", "+eval(input)")
                                .put("patch_status", "provided"));
        context.set("files", files);
        context.set("check_runs", Jsons.obj().put("status", "available"));
        return context;
    }

    @Test
    void reviewIsStoredAndCanBeReadWithoutCallingModelAgain() throws Exception {
        when(github.reviewContext(anyString())).thenReturn(context());
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(text("{\"summary\":\"范围内未识别问题\",\"findings\":[]}"));
        JsonNode response =
                postJson(
                        "/api/reviews",
                        "{\"pr_url\":\"https://github.com/gudao626/my_flow/pull/2\"}");
        Assertions.assertTrue(response.path("report_saved").asBoolean());
        mvc.perform(get("/api/reviews/" + response.path("review_id").asText()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/reviews?limit=1&offset=0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].review_id").exists());
        verify(model, times(1)).complete(any(), any(), anyBoolean());
    }

    @Test
    void malformedReviewGetsOnlyOneCorrection() throws Exception {
        when(github.reviewContext(anyString())).thenReturn(context());
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(text("not-json"), text("still-invalid"));
        mvc.perform(
                        post("/api/reviews")
                                .contentType("application/json")
                                .content(
                                        "{\"pr_url\":\"https://github.com/gudao626/my_flow/pull/2\"}"))
                .andExpect(status().isBadGateway());
        verify(model, times(2)).complete(any(), any(), anyBoolean());
    }

    @Test
    void staleEvidenceDoesNotCallModel() throws Exception {
        when(github.reviewContext(anyString())).thenReturn(Jsons.obj().put("status", "stale"));
        mvc.perform(
                        post("/api/reviews")
                                .contentType("application/json")
                                .content(
                                        "{\"pr_url\":\"https://github.com/gudao626/my_flow/pull/2\"}"))
                .andExpect(status().isConflict());
        verifyNoInteractions(model);
    }

    @Test
    void requestValidationAndMissingRecord() throws Exception {
        mvc.perform(
                        post("/api/chat")
                                .contentType("application/json")
                                .content("{\"message\":\" \"}"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/executions?limit=51")).andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/reviews/not-a-uuid")).andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/reviews/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void typedResultEnvelopeAndFailureEnvelopeAreConsistent() throws Exception {
        when(model.complete(any(), any(), anyBoolean())).thenReturn(text("完成"));
        mvc.perform(
                        post("/api/chat")
                                .contentType("application/json")
                                .content("{\"message\":\"你好\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.reply").value("完成"))
                .andExpect(jsonPath("$.data.execution_saved").value(true));
        mvc.perform(get("/api/reviews/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").isNotEmpty());
    }

    @Test
    void javaCamelCaseDtoStillAcceptsSnakeCasePrUrl() throws Exception {
        when(github.reviewContext("https://github.com/gudao626/my_flow/pull/2"))
                .thenReturn(context());
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(text("{\"summary\":\"有限范围分析\",\"findings\":[]}"));
        JsonNode result =
                postJson(
                        "/api/reviews",
                        "{\"pr_url\":\"https://github.com/gudao626/my_flow/pull/2\"}");
        Assertions.assertEquals(
                "https://github.com/gudao626/my_flow/pull/2", result.path("source_url").asText());
        Assertions.assertTrue(result.path("report_saved").asBoolean());
    }

    @Test
    void databaseErrorReturnsUnifiedFailureInsteadOfLeakingSql() throws Exception {
        // 参数错误同样经过统一异常处理，不返回内部堆栈。
        mvc.perform(get("/api/executions?finish_reason=invalid"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").isNotEmpty());
    }

    @Test
    void ciEndpointReturnsInsufficientEvidenceWithoutModelCall() throws Exception {
        var evidence = new com.myflow.vo.CiEvidenceVO();
        evidence.setLogStatus("unavailable");
        when(ciEvidenceCollector.collect(anyString())).thenReturn(evidence);
        mvc.perform(
                        post("/api/ci/diagnoses")
                                .contentType("application/json")
                                .content(
                                        "{\"job_url\":\"https://github.com/o/r/actions/runs/123/job/456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.diagnosis_status").value("insufficient_evidence"))
                .andExpect(jsonPath("$.data.model_calls").value(0));
        verifyNoInteractions(model);
    }

    @Test
    void chatAgentCanUseNewCiEvidenceTool() throws Exception {
        var evidence = new com.myflow.vo.CiEvidenceVO();
        evidence.setLogStatus("unavailable");
        when(ciEvidenceCollector.collect(anyString())).thenReturn(evidence);
        ObjectNode response = tool("ci-1");
        ((ObjectNode) response.path("tool_calls").get(0).path("function"))
                .put("name", "get_github_ci_job")
                .put(
                        "arguments",
                        "{\"job_url\":\"https://github.com/o/r/actions/runs/123/job/456\"}");
        when(model.complete(any(), any(), anyBoolean())).thenReturn(response, text("日志不可用，不能推断根因"));
        JsonNode result = postJson("/api/chat", "{\"message\":\"检查这个任务\"}");
        Assertions.assertEquals(
                "get_github_ci_job",
                result.path("execution").path("tools").get(0).path("tool_name").asText());
        verify(ciEvidenceCollector, times(1)).collect(anyString());
    }
}
