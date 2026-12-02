package com.myflow.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.myflow.common.*;
import com.myflow.exception.BusinessException;
import com.myflow.github.CiEvidenceCollector;
import com.myflow.github.GitHubTools;
import com.myflow.github.IssueEvidenceCollector;
import com.myflow.github.RepoHealthCollector;
import com.myflow.service.IActionDraftService;
import com.myflow.service.IKnowledgeService;
import com.myflow.service.IProjectMemoryService;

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
    private final RepoHealthCollector repoHealthCollector;
    private final IActionDraftService actionDraftService;
    private final IProjectMemoryService projectMemoryService;
    private final ArrayNode definitions = Jsons.arr();

    public ToolRegistry(
            GitHubTools github,
            CiEvidenceCollector ciEvidenceCollector,
            IssueEvidenceCollector issueEvidenceCollector,
            IKnowledgeService knowledgeService,
            RepoHealthCollector repoHealthCollector,
            IActionDraftService actionDraftService,
            IProjectMemoryService projectMemoryService) {
        this.github = github;
        this.ciEvidenceCollector = ciEvidenceCollector;
        this.issueEvidenceCollector = issueEvidenceCollector;
        this.knowledgeService = knowledgeService;
        this.repoHealthCollector = repoHealthCollector;
        this.actionDraftService = actionDraftService;
        this.projectMemoryService = projectMemoryService;
        add(
                "search_knowledge",
                "Search manually imported project documents. Supply concise query keywords; return"
                        + " original chunks, citation IDs, source labels and line ranges. This is"
                        + " lexical retrieval, not live repository data.",
                "query");
        add(
                "search_project_memory",
                "Search ONLY human-approved long-term project memories for one GitHub repo. Supply"
                    + " repo_url and query; notes are not live facts.",
                "repo_url",
                "query");
        add(
                "propose_project_memory",
                "Save a LOCAL pending memory candidate for one GitHub repo. Human approval is"
                    + " required before retrieval. Use only when asked to remember a reusable"
                    + " insight.",
                "repo_url",
                "content",
                "source_ref");
        add(
                "get_github_issue",
                "Read one GitHub Issue's sanitized title, body evidence, labels and current"
                        + " assignees. Supply issue_url, not PR URL.",
                "issue_url");
        add(
                "create_issue_comment_draft",
                "Create a LOCAL pending Issue comment draft. This NEVER posts to GitHub; a human"
                        + " must inspect and confirm separately. Use only when the user explicitly"
                        + " asks to draft a comment.",
                "issue_url",
                "body");
        add(
                "get_repo_health",
                "Read a bounded GitHub repository snapshot: open Issues, PRs and recent"
                    + " default-branch Actions runs. Counts are samples, not totals; no model call"
                    + " inside this tool.",
                "repo_url");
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
        add(name, description, takesUrl ? new String[] {"pr_url"} : new String[0]);
    }

    private void add(String name, String description, String... parameterNames) {
        ObjectNode properties = Jsons.obj();
        ArrayNode required = Jsons.arr();
        // 所有参数都是必填字符串；零参数工具传空数组，草稿工具传两个参数名。
        for (String parameterName : parameterNames) {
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
        if ("search_project_memory".equals(name)) {
            if (arguments.size() != 2
                    || !arguments.path("repo_url").isTextual()
                    || !arguments.path("query").isTextual())
                throw new BusinessException(502, "Expected repo_url and query strings");
            return Jsons.write(
                    projectMemoryService.search(
                            arguments.path("repo_url").asText(),
                            arguments.path("query").asText(),
                            5));
        }
        if ("propose_project_memory".equals(name)) {
            if (arguments.size() != 3
                    || !arguments.path("repo_url").isTextual()
                    || !arguments.path("content").isTextual()
                    || !arguments.path("source_ref").isTextual())
                throw new BusinessException(
                        502, "Expected repo_url, content and source_ref strings");
            // 候选只进入 pending；批准接口绝不注册为模型工具。
            return Jsons.write(
                    projectMemoryService.propose(
                            arguments.path("repo_url").asText(),
                            arguments.path("content").asText(),
                            arguments.path("source_ref").asText()));
        }
        if ("get_github_issue".equals(name)) {
            if (arguments.size() != 1 || !arguments.path("issue_url").isTextual())
                throw new BusinessException(502, "Expected only an issue_url string");
            // 工具只采集事实，不嵌套调用模型，也不自动生成独立分诊报告。
            return Jsons.write(
                    issueEvidenceCollector.collect(arguments.path("issue_url").asText()));
        }
        if ("get_repo_health".equals(name)) {
            if (arguments.size() != 1 || !arguments.path("repo_url").isTextual())
                throw new BusinessException(502, "Expected only a repo_url string");
            // 聊天工具只读取证据；独立报告需从仓库健康页面显式创建并保存。
            return Jsons.write(repoHealthCollector.collect(arguments.path("repo_url").asText()));
        }
        if ("create_issue_comment_draft".equals(name)) {
            if (arguments.size() != 2
                    || !arguments.path("issue_url").isTextual()
                    || !arguments.path("body").isTextual())
                throw new BusinessException(502, "Expected issue_url and body strings");
            // Agent 永远只能创建本地草稿；确认接口不注册为工具。
            return Jsons.write(
                    actionDraftService.create(
                            arguments.path("issue_url").asText(), arguments.path("body").asText()));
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
