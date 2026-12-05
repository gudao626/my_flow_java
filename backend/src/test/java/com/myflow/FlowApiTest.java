package com.myflow;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.myflow.common.*;
import com.myflow.github.GitHubClient;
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

/** 真正运行 Spring MVC + LangGraph4j + MySQL，只有模型/GitHub 被替换。 */
@SpringBootTest
@AutoConfigureMockMvc
class FlowApiTest {
    @Autowired MockMvc mvc;
    @MockBean ChatModel model;
    @MockBean GitHubTools github;
    @MockBean com.myflow.github.CiEvidenceCollector ciEvidenceCollector;
    @MockBean com.myflow.github.CiJobDiscovery ciJobDiscovery;
    @MockBean com.myflow.github.IssueEvidenceCollector issueEvidenceCollector;
    @MockBean GitHubClient githubClient;
    @Autowired com.myflow.service.IKnowledgeService knowledgeService;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        MysqlTestDatabase.register(registry);
        // 与开发机 .env 解耦：本用例明确验证“未配置审批密钥”的返回语义。
        registry.add("myflow.action-approval-key", () -> "");
    }

    @BeforeEach
    void resetMocks() {
        reset(
                model,
                github,
                ciEvidenceCollector,
                ciJobDiscovery,
                issueEvidenceCollector,
                githubClient);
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
    void repoHealthSnapshotIsPersistedAndHistoryDoesNotReadGithubAgain() throws Exception {
        String base = "/repos/o/r";
        when(githubClient.get(base))
                .thenReturn(
                        new GitHubClient.Result(
                                Jsons.obj().put("full_name", "o/r").put("default_branch", "main"),
                                false));
        when(githubClient.get(base + "/issues?state=open&per_page=20"))
                .thenReturn(new GitHubClient.Result(Jsons.arr(), false));
        when(githubClient.get(base + "/pulls?state=open&per_page=20"))
                .thenReturn(new GitHubClient.Result(Jsons.arr(), false));
        var runs = Jsons.obj().put("total_count", 0);
        runs.set("workflow_runs", Jsons.arr());
        when(githubClient.get(base + "/actions/runs?branch=main&per_page=10"))
                .thenReturn(new GitHubClient.Result(runs, false));

        JsonNode report = postJson("/api/repo-health", "{\"repo_url\":\"https://github.com/o/r\"}");
        Assertions.assertTrue(report.path("report_saved").asBoolean());
        String id = report.path("snapshot_id").asText();
        mvc.perform(get("/api/repo-health/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.repo_url").value("https://github.com/o/r"));
        mvc.perform(get("/api/repo-health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].snapshot_id").value(id));
        verify(githubClient, times(4)).get(anyString());
    }

    @Test
    void issueCommentDraftIsStoredWithoutGithubWriteAndCanBeCancelled() throws Exception {
        when(githubClient.get("/repos/o/r/issues/4"))
                .thenReturn(
                        new GitHubClient.Result(
                                Jsons.obj().put("number", 4).put("state", "open"), false));
        JsonNode created =
                postJson(
                        "/api/action-drafts",
                        "{\"issue_url\":\"https://github.com/o/r/issues/4\",\"body\":\"请补充复现步骤。\"}");
        String id = created.path("id").asText();
        Assertions.assertEquals("pending", created.path("status").asText());
        mvc.perform(get("/api/action-drafts/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.body").value("请补充复现步骤。"));
        mvc.perform(post("/api/action-drafts/" + id + "/confirm"))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(post("/api/action-drafts/" + id + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("cancelled"));
        verify(githubClient, never()).postIssueComment(any(), anyString());
    }

    @Test
    void knowledgeImportSearchAndAgentToolUseRealIndex() throws Exception {
        JsonNode document =
                postJson(
                        "/api/knowledge/documents",
                        "{\"title\":\"项目约定\",\"source_ref\":\"docs/guide.md\",\"content\":\"heliosprotocol"
                            + " 后端端口为 8001。\"}");
        mvc.perform(get("/api/knowledge/search").param("q", "heliosprotocol"))
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data.hits[0].document_id")
                                .value(document.path("document_id").asText()));
        mvc.perform(get("/api/knowledge/documents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].content").doesNotExist());
        mvc.perform(get("/api/knowledge/documents/" + document.path("document_id").asText()))
                .andExpect(status().isOk());
        ObjectNode response = tool("knowledge-1");
        ((ObjectNode) response.path("tool_calls").get(0).path("function"))
                .put("name", "search_knowledge")
                .put("arguments", "{\"query\":\"heliosprotocol\"}");
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(response, text("依据文档，端口为 8001。"));
        JsonNode answer = postJson("/api/chat", "{\"message\":\"查询项目后端端口\"}");
        Assertions.assertEquals(
                "search_knowledge",
                answer.path("execution").path("tools").get(0).path("tool_name").asText());
        verify(model, times(2)).complete(any(), any(), anyBoolean());
        verifyNoInteractions(github, ciEvidenceCollector, issueEvidenceCollector);
    }

    @Test
    void chatKnowledgeToolUsesRepositoryFromUserMessage() throws Exception {
        String term = "agentrepo" + UUID.randomUUID().toString().replace("-", "");
        String alpha = "https://github.com/demo/alpha", beta = "https://github.com/demo/beta";
        for (String repo : List.of(alpha, beta)) {
            postJson("/api/knowledge/documents", Jsons.obj()
                    .put("title", "仓库范围 " + repo)
                    .put("repo_url", repo)
                    .put("source_ref", "docs/shared.md")
                    .put("content", term + " " + repo).toString());
        }
        ObjectNode response = tool("scoped-knowledge-1");
        ((ObjectNode) response.path("tool_calls").get(0).path("function"))
                .put("name", "search_knowledge")
                .put("arguments", Jsons.obj().put("query", term).toString());
        when(model.complete(any(), any(), anyBoolean())).thenReturn(response).thenAnswer(invocation -> {
            ArrayNode messages = invocation.getArgument(0);
            String content = "";
            for (JsonNode item : messages)
                if ("tool".equals(item.path("role").asText())) content = item.path("content").asText();
            JsonNode retrieved = Jsons.parse(content);
            Assertions.assertEquals(alpha, retrieved.path("repo_url").asText());
            Assertions.assertEquals(1, retrieved.path("hits").size());
            Assertions.assertEquals(alpha, retrieved.path("hits").get(0).path("repo_url").asText());
            return text("已按仓库检索。");
        });
        postJson("/api/chat", Jsons.obj().put("message", "请查询 " + alpha + " 的 " + term).toString());
    }

    @Test
    void knowledgeEndpointsValidateInputsWithoutModelCalls() throws Exception {
        mvc.perform(get("/api/knowledge/search")).andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/knowledge/documents").contentType("application/json").content("{}"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/knowledge/search").param("q", "***"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/knowledge/documents?limit=51"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/knowledge/documents/not-a-uuid"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/knowledge/documents/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
        verifyNoInteractions(model);
    }

    @Test
    void knowledgeActivationEndpointChangesCurrentWithoutCallingModel() throws Exception {
        var request = KnowledgeTest.request("endpointoldversion");
        request.setSourceRef("endpoint-" + UUID.randomUUID());
        var first = knowledgeService.importDocument(request);
        request.setContent("endpointnewversion");
        var second = knowledgeService.importDocument(request);
        mvc.perform(post("/api/knowledge/documents/" + first.getDocumentId() + "/activate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(true));
        mvc.perform(get("/api/knowledge/search").param("q", "endpointnewversion"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hits.length()").value(0))
                .andExpect(jsonPath("$.data.active_versions_only").value(true));
        mvc.perform(get("/api/knowledge/documents/" + second.getDocumentId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));
        mvc.perform(post("/api/knowledge/documents/" + UUID.randomUUID() + "/activate"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/knowledge/documents/not-a-uuid/activate"))
                .andExpect(status().isUnprocessableEntity());
        verifyNoInteractions(model, github, ciEvidenceCollector, issueEvidenceCollector);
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
    void workflowRunsModelsThenHistoryReadsWithoutUpstreamCalls() throws Exception {
        when(github.reviewContext(anyString())).thenReturn(context());
        var evidence = new com.myflow.vo.CiEvidenceVO();
        evidence.setSourceUrl("https://github.com/gudao626/my_flow/actions/runs/123/job/456");
        evidence.setHeadSha("a".repeat(40));
        evidence.setStatus("completed");
        evidence.setConclusion("failure");
        evidence.setLogStatus("available");
        var excerpt = new com.myflow.vo.CiEvidenceVO.Excerpt();
        excerpt.setId("E1");
        excerpt.setStartLine(1);
        excerpt.setText("error: cannot find symbol");
        evidence.getExcerpts().add(excerpt);
        when(ciEvidenceCollector.collect(anyString())).thenReturn(evidence);
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(
                        text("{\"summary\":\"在有限差异内未识别问题\",\"findings\":[]}"),
                        text(
                                "{\"summary\":\"编译错误需要核查\",\"hypotheses\":[{\"cause\":\"符号无法解析\",\"evidence_id\":\"E1\",\"evidence_quote\":\"cannot"
                                    + " find symbol\",\"suggestion\":\"检查类定义和导入\"}]}"));
        JsonNode report =
                postJson(
                        "/api/workflows",
                        "{\"pr_url\":\"https://github.com/gudao626/my_flow/pull/2\",\"job_url\":\"https://github.com/gudao626/my_flow/actions/runs/123/job/456\"}");
        Assertions.assertTrue(report.path("report_saved").asBoolean());
        Assertions.assertEquals(4, report.path("steps").size());
        Assertions.assertEquals("matched", report.path("version_assessment").asText());
        Assertions.assertEquals(2, report.path("model_calls").asInt());
        Assertions.assertEquals("needs_attention", report.path("status").asText());
        verify(model, times(2)).complete(any(), any(), anyBoolean());
        clearInvocations(model, github, ciEvidenceCollector);
        String saved =
                mvc.perform(get("/api/workflows/" + report.path("run_id").asText()))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        Assertions.assertEquals(report, Jsons.parse(saved).path("data"));
        mvc.perform(get("/api/workflows?limit=1&offset=0")).andExpect(status().isOk());
        mvc.perform(get("/api/workflows?limit=51")).andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/workflows/" + UUID.randomUUID())).andExpect(status().isNotFound());
        verifyNoInteractions(model, github, ciEvidenceCollector);
    }

    @Test
    void jobDiscoveryEndpointReturnsCandidatesWithoutRunningGraphOrModel() throws Exception {
        var candidates = new com.myflow.vo.CiJobDiscoveryVO();
        candidates.setPrUrl("https://github.com/o/r/pull/1");
        candidates.setHeadSha("a".repeat(40));
        candidates.setStatus("available");
        var job = new com.myflow.vo.CiJobDiscoveryVO.Job();
        job.setJobUrl("https://github.com/o/r/actions/runs/123/job/456");
        candidates.getJobs().add(job);
        when(ciJobDiscovery.discover(candidates.getPrUrl())).thenReturn(candidates);
        mvc.perform(get("/api/workflows/ci-jobs").param("pr_url", candidates.getPrUrl()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.head_sha").value("a".repeat(40)))
                .andExpect(jsonPath("$.data.jobs[0].job_url").value(job.getJobUrl()));
        verify(ciJobDiscovery).discover(candidates.getPrUrl());
        verifyNoInteractions(model, github, ciEvidenceCollector, issueEvidenceCollector);
    }

    @Test
    void nestedModelItemKeepsPublicJsonNames() throws Exception {
        mvc.perform(get("/api/models"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.models[0].id").isString())
                .andExpect(jsonPath("$.data.models[0].display_name").isString())
                .andExpect(jsonPath("$.data.models[0].supports_thinking").value(false))
                .andExpect(jsonPath("$.data.models[0].displayName").doesNotExist())
                .andExpect(jsonPath("$.data.models[0].api_key").doesNotExist());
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
    void sharedFindingKeepsAllFieldsWhenSavedAndRead() throws Exception {
        when(github.reviewContext(anyString())).thenReturn(context());
        ObjectNode analysis = Jsons.obj().put("summary", "需要核实动态执行的输入来源");
        ObjectNode finding =
                Jsons.obj()
                        .put("severity", "high")
                        .put("filename", "app.java")
                        .put("title", "核实动态执行输入")
                        .put("explanation", "如果输入不可信，可能存在执行风险")
                        .put("evidence", "eval(input)")
                        .put("suggestion", "检查输入来源并限制可执行内容");
        analysis.putArray("findings").add(finding);
        when(model.complete(any(), any(), anyBoolean())).thenReturn(text(analysis.toString()));

        JsonNode report =
                postJson("/api/reviews", "{\"pr_url\":\"https://github.com/o/r/pull/1\"}");
        Assertions.assertEquals(finding, report.path("findings").get(0));
        String stored =
                mvc.perform(get("/api/reviews/" + report.path("review_id").asText()))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        Assertions.assertEquals(finding, Jsons.parse(stored).path("data").path("findings").get(0));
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
        evidence.setSourceUrl("https://github.com/o/r/actions/runs/123/job/456");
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
                .andExpect(jsonPath("$.data.report_saved").value(true))
                .andExpect(jsonPath("$.data.diagnosis_id").isString())
                .andExpect(jsonPath("$.data.model_calls").value(0));
        verifyNoInteractions(model);
    }

    @Test
    void ciReportsArePagedAndFilteredWithoutCallingGithubOrModelAgain() throws Exception {
        String jobA = "https://github.com/o/history/actions/runs/11111/job/22222";
        String jobB = "https://github.com/o/history/actions/runs/11111/job/33333";
        var evidence = new com.myflow.vo.CiEvidenceVO();
        evidence.setSourceUrl(jobA);
        evidence.setHeadSha("a".repeat(40));
        evidence.setLogStatus("available");
        var excerpt = new com.myflow.vo.CiEvidenceVO.Excerpt();
        excerpt.setId("E1");
        excerpt.setStartLine(1);
        excerpt.setText("error: cannot find symbol");
        evidence.getExcerpts().add(excerpt);
        when(ciEvidenceCollector.collect(jobA)).thenReturn(evidence);
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(
                        text(
                                "{\"summary\":\"编译错误\",\"hypotheses\":[{\"cause\":\"符号不可解析\",\"evidence_id\":\"E1\",\"evidence_quote\":\"cannot"
                                    + " find symbol\",\"suggestion\":\"检查类定义和导入\"}]}"));
        JsonNode first = postJson("/api/ci/diagnoses", Jsons.obj().put("job_url", jobA).toString());
        JsonNode second =
                postJson("/api/ci/diagnoses", Jsons.obj().put("job_url", jobA).toString());
        Assertions.assertNotEquals(first.path("diagnosis_id"), second.path("diagnosis_id"));
        var other = new com.myflow.vo.CiEvidenceVO();
        other.setSourceUrl(jobB);
        when(ciEvidenceCollector.collect(jobB)).thenReturn(other);
        postJson("/api/ci/diagnoses", Jsons.obj().put("job_url", jobB).toString());
        verify(model, times(2)).complete(any(), any(), anyBoolean());
        clearInvocations(model, ciEvidenceCollector);

        mvc.perform(get("/api/ci/diagnoses").param("job_url", jobA + "/").param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(
                        jsonPath("$.data.items[0].diagnosis_id")
                                .value(second.path("diagnosis_id").asText()));
        mvc.perform(
                        get("/api/ci/diagnoses")
                                .param("job_url", jobA)
                                .param("limit", "1")
                                .param("offset", "1"))
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data.items[0].diagnosis_id")
                                .value(first.path("diagnosis_id").asText()));
        String stored =
                mvc.perform(get("/api/ci/diagnoses/" + first.path("diagnosis_id").asText()))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        Assertions.assertEquals(first, Jsons.parse(stored).path("data"));
        // 返回的 model_calls 是生成报告时的历史用量，不代表本次 GET 又调用了模型。
        verifyNoInteractions(model, ciEvidenceCollector);
    }

    @Test
    void ciHistoryRejectsInvalidParametersAndMissingIds() throws Exception {
        mvc.perform(get("/api/ci/diagnoses?limit=51")).andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/ci/diagnoses?offset=-1")).andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/ci/diagnoses").param("job_url", "https://example.com/job/1"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/ci/diagnoses/not-a-uuid"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/ci/diagnoses/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));
        verifyNoInteractions(model, ciEvidenceCollector);
    }

    @Test
    void issueReportsPersistAndHistoryDoesNotCallUpstream() throws Exception {
        var evidence = IssueTriageTest.evidence();
        when(issueEvidenceCollector.collect(anyString())).thenReturn(evidence);
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(text(IssueTriageTest.analysis().toString()));
        String request = Jsons.obj().put("issue_url", evidence.getSourceUrl()).toString();
        JsonNode first = postJson("/api/issues/triages", request);
        JsonNode second = postJson("/api/issues/triages", request);
        Assertions.assertTrue(first.path("report_saved").asBoolean());
        Assertions.assertNotEquals(first.path("triage_id"), second.path("triage_id"));
        clearInvocations(model, issueEvidenceCollector);
        mvc.perform(
                        get("/api/issues/triages")
                                .param("issue_url", evidence.getSourceUrl() + "/")
                                .param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(
                        jsonPath("$.data.items[0].triage_id")
                                .value(second.path("triage_id").asText()));
        mvc.perform(
                        get("/api/issues/triages")
                                .param("issue_url", evidence.getSourceUrl())
                                .param("limit", "1")
                                .param("offset", "1"))
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.data.items[0].triage_id")
                                .value(first.path("triage_id").asText()));
        mvc.perform(
                        get("/api/issues/triages")
                                .param("issue_url", "https://github.com/o/other/issues/12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));
        String stored =
                mvc.perform(get("/api/issues/triages/" + first.path("triage_id").asText()))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        Assertions.assertEquals(first, Jsons.parse(stored).path("data"));
        verifyNoInteractions(model, issueEvidenceCollector);
    }

    @Test
    void issueEndpointChecksInputAndMissingReports() throws Exception {
        mvc.perform(
                        post("/api/issues/triages")
                                .contentType("application/json")
                                .content("{\"issue_url\":\" \"}"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/issues/triages?limit=51"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/issues/triages?offset=-1"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(
                        get("/api/issues/triages")
                                .param("issue_url", "https://evil.test/o/r/issues/12"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/issues/triages/not-a-uuid"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/issues/triages/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
        verifyNoInteractions(model, issueEvidenceCollector);
    }

    @Test
    void chatAgentCanUseIssueToolWithoutCreatingTriageReports() throws Exception {
        when(issueEvidenceCollector.collect(anyString())).thenReturn(IssueTriageTest.evidence());
        ObjectNode response = tool("issue-1");
        ((ObjectNode) response.path("tool_calls").get(0).path("function"))
                .put("name", "get_github_issue")
                .put("arguments", "{\"issue_url\":\"https://github.com/o/r/issues/12\"}");
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(response, text("已取得 Issue，影响范围需要补充"));
        // 图只执行采集工具；独立分诊报告数量不能因此增加。
        String before =
                mvc.perform(get("/api/issues/triages"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        JsonNode result = postJson("/api/chat", "{\"message\":\"查询这个 Issue\"}");
        String after =
                mvc.perform(get("/api/issues/triages"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        Assertions.assertEquals(
                Jsons.parse(before).path("data").path("total"),
                Jsons.parse(after).path("data").path("total"));
        Assertions.assertEquals(
                "get_github_issue",
                result.path("execution").path("tools").get(0).path("tool_name").asText());
        verify(issueEvidenceCollector, times(1)).collect(anyString());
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
