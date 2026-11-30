package com.myflow.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.myflow.common.*;
import com.myflow.exception.BusinessException;
import com.myflow.github.CiEvidenceCollector;
import com.myflow.github.GitHubTools;
import com.myflow.github.IssueEvidenceCollector;
import com.myflow.service.IKnowledgeService;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Component
public class ToolRegistry {
    private final GitHubTools github;
    private final CiEvidenceCollector ciEvidenceCollector;
    private final IssueEvidenceCollector issueEvidenceCollector;
    private final IKnowledgeService knowledgeService;
    private final ArrayNode definitions = Jsons.arr();

    public ToolRegistry(
            GitHubTools github,
            CiEvidenceCollector ciEvidenceCollector,
            IssueEvidenceCollector issueEvidenceCollector,
            IKnowledgeService knowledgeService) {
        this.github = github;
        this.ciEvidenceCollector = ciEvidenceCollector;
        this.issueEvidenceCollector = issueEvidenceCollector;
        this.knowledgeService = knowledgeService;
        add(
                "search_knowledge",
                "Search manually imported project documents. Supply concise query keywords; return"
                    + " original chunks, citation IDs, source labels and line ranges. This is"
                    + " lexical retrieval, not live repository data.",
                "query");
        add(
                "get_github_issue",
                "Read one GitHub Issue's sanitized title, body evidence, labels and current"
                        + " assignees. Supply issue_url, not PR URL.",
                "issue_url");
        add(
                "get_github_ci_job",
                "Read one GitHub Actions Job's metadata and bounded sanitized failure log excerpts."
                        + " Supply job_url, not PR URL.",
                "job_url");
        add("get_utc_time", "Return current UTC time from the server.", false);
        add("get_github_pr", "Read PR metadata and current head CI checks.", true);
        add(
                "get_github_pr_files",
                "Read bounded PR file patches, reporting missing/truncated evidence.",
                true);
        add(
                "get_github_pr_review_context",
                "Read PR code and CI together with head/base version checks; prefer for combined"
                        + " review.",
                true);
    }

    private void add(String name, String description, boolean takesUrl) {
        add(name, description, takesUrl ? "pr_url" : null);
    }

    private void add(String name, String description, String parameterName) {
        ObjectNode properties = Jsons.obj();
        ArrayNode required = Jsons.arr();
        if (parameterName != null) {
            properties.set(parameterName, Jsons.obj().put("type", "string"));
            required.add(parameterName);
        }
        ObjectNode params = Jsons.obj().put("type", "object").put("additionalProperties", false);
        params.set("properties", properties);
        params.set("required", required);
        ObjectNode function = Jsons.obj().put("name", name).put("description", description);
        function.set("parameters", params);
        ObjectNode tool = Jsons.obj().put("type", "function");
        tool.set("function", function);
        definitions.add(tool);
    }

    public ArrayNode definitions() {
        return definitions.deepCopy();
    }

    public boolean known(String name) {
        for (JsonNode tool : definitions)
            if (name.equals(tool.path("function").path("name").asText())) return true;
        return false;
    }

    public String execute(JsonNode call) {
        if (!"function".equals(call.path("type").asText()) || !call.path("function").isObject())
            throw new BusinessException(502, "Invalid tool call");
        String name = call.path("function").path("name").asText();
        if (!known(name)) throw new BusinessException(502, "Unsupported tool call");
        JsonNode arguments = Jsons.parse(call.path("function").path("arguments").asText());
        if (!arguments.isObject())
            throw new BusinessException(502, "Tool arguments must be an object");
        if ("get_utc_time".equals(name)) {
            if (!arguments.isEmpty())
                throw new BusinessException(502, "get_utc_time takes no arguments");
            return Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
        }
        if ("get_github_ci_job".equals(name)) {
            if (arguments.size() != 1 || !arguments.path("job_url").isTextual())
                throw new BusinessException(502, "Expected only a job_url string");
            return Jsons.write(ciEvidenceCollector.collect(arguments.path("job_url").asText()));
        }
        if ("search_knowledge".equals(name)) {
            if (arguments.size() != 1 || !arguments.path("query").isTextual())
                throw new BusinessException(502, "Expected only a query string");
            // 工具只检索本地证据，不在工具内嵌套调用模型。
            return Jsons.write(knowledgeService.search(arguments.path("query").asText(), 5));
        }
        if ("get_github_issue".equals(name)) {
            if (arguments.size() != 1 || !arguments.path("issue_url").isTextual())
                throw new BusinessException(502, "Expected only an issue_url string");
            // 工具只采集事实，不嵌套调用模型，也不自动生成独立分诊报告。
            return Jsons.write(
                    issueEvidenceCollector.collect(arguments.path("issue_url").asText()));
        }
        if (arguments.size() != 1 || !arguments.path("pr_url").isTextual())
            throw new BusinessException(502, "Expected only a pr_url string");
        String url = arguments.path("pr_url").asText();
        return switch (name) {
            case "get_github_pr" -> github.getPr(url).toString();
            case "get_github_pr_files" -> github.getFiles(url).toString();
            case "get_github_pr_review_context" -> github.reviewContext(url).toString();
            default -> throw new BusinessException(502, "Unsupported tool call");
        };
    }
}
