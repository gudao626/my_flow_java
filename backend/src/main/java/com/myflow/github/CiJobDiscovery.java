package com.myflow.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.myflow.exception.BusinessException;
import com.myflow.vo.CiJobDiscoveryVO;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/** 按 PR head SHA 查有限的 Actions Runs 和 Jobs，供用户选择一个具体 Job。 */
@Component
@RequiredArgsConstructor
public class CiJobDiscovery {
    static final int MAX_RUNS = 3;
    static final int MAX_JOBS_PER_RUN = 20;
    private static final Pattern SHA = Pattern.compile("[a-fA-F0-9]{40}");
    private static final Pattern ID = Pattern.compile("[1-9][0-9]{0,18}");
    private final GitHubClient github;

    public CiJobDiscoveryVO discover(String prUrl) {
        var pr = GitHubTools.parsePr(prUrl);
        var before = github.get(pr.path()).body();
        String head = sha(before, "head"), base = sha(before, "base");
        var result = new CiJobDiscoveryVO();
        result.setPrUrl(pr.url());
        result.setHeadSha(head);
        result.getLimitations().add("仅查询最多 3 次工作流运行、每次最多 20 个最新尝试的 Job；结果可能不完整。");
        result.getLimitations().add("只发现 Actions Job；第三方检查和必需检查规则不在此列表内。");
        result.getLimitations().add("同 SHA 只是候选关系；请人工选择 Job，工作流执行时会再次核对提交版本。");

        // GitHub API 固定主机；head_sha 由 GitHub PR 响应校验得到，不能由浏览器任意拼 URL。
        var runs =
                github.get(
                        pr.repoPath() + "/actions/runs?head_sha=" + head + "&per_page=" + MAX_RUNS);
        JsonNode runRows = rows(runs.body(), "workflow_runs");
        boolean incomplete =
                runs.hasNext() || runs.body().path("total_count").asLong() > runRows.size();
        for (JsonNode run : runRows) {
            if (!head.equalsIgnoreCase(run.path("head_sha").asText())) {
                incomplete = true;
                continue;
            }
            String runId = id(run.path("id"));
            var jobs =
                    github.get(
                            pr.repoPath()
                                    + "/actions/runs/"
                                    + runId
                                    + "/jobs?filter=latest&per_page="
                                    + MAX_JOBS_PER_RUN);
            JsonNode jobRows = rows(jobs.body(), "jobs");
            incomplete |=
                    jobs.hasNext() || jobs.body().path("total_count").asLong() > jobRows.size();
            for (JsonNode job : jobRows) {
                // 只接受同 run 且同提交的元数据；自己构造规范 Job URL，不信任上游 html_url。
                if (!runId.equals(job.path("run_id").asText())
                        || !head.equalsIgnoreCase(job.path("head_sha").asText())) {
                    incomplete = true;
                    continue;
                }
                String jobId = id(job.path("id"));
                var candidate = new CiJobDiscoveryVO.Job();
                candidate.setRunId(runId);
                candidate.setJobId(jobId);
                candidate.setJobUrl(
                        "https://github.com/"
                                + pr.owner()
                                + "/"
                                + pr.repo()
                                + "/actions/runs/"
                                + runId
                                + "/job/"
                                + jobId);
                candidate.setName(shortText(job.path("name")));
                candidate.setStatus(shortText(job.path("status")));
                candidate.setConclusion(shortText(job.path("conclusion")));
                result.getJobs().add(candidate);
            }
        }
        // 前后再观察一次 PR 版本；变化时丢弃候选，避免页面让用户选择过期提交。
        var after = github.get(pr.path()).body();
        if (!head.equalsIgnoreCase(sha(after, "head"))
                || !base.equalsIgnoreCase(sha(after, "base"))) {
            result.getJobs().clear();
            result.setStatus("stale");
            result.getLimitations().add("查询期间 PR 版本变化，候选已丢弃；请重新查询。");
        } else {
            result.setStatus(
                    incomplete ? "incomplete" : result.getJobs().isEmpty() ? "empty" : "available");
        }
        return result;
    }

    private static String sha(JsonNode pr, String side) {
        String value = pr.path(side).path("sha").asText();
        if (!SHA.matcher(value).matches())
            throw new BusinessException(502, "GitHub 返回了无效的 PR SHA。");
        return value;
    }

    private static String id(JsonNode value) {
        String text = value.asText();
        if (!ID.matcher(text).matches()) throw new BusinessException(502, "GitHub 返回了无效的运行编号。");
        return text;
    }

    private static JsonNode rows(JsonNode data, String field) {
        JsonNode rows = data.path(field), count = data.path("total_count");
        if (!rows.isArray()
                || rows.size() > ("jobs".equals(field) ? MAX_JOBS_PER_RUN : MAX_RUNS)
                || !count.isIntegralNumber()
                || count.asLong() < rows.size())
            throw new BusinessException(502, "GitHub 返回了无效的 Actions 列表。");
        return rows;
    }

    private static String shortText(JsonNode value) {
        String text = value.isTextual() ? value.asText() : "";
        return text.substring(0, Math.min(200, text.length()));
    }
}
