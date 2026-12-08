package com.myflow.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.myflow.exception.BusinessException;
import com.myflow.vo.RepoHealthVO;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.regex.Pattern;

/** 只读 GitHub 数据采集；不调用模型，也不把采样数量伪装成全量统计。 */
@Component
@RequiredArgsConstructor
public class RepoHealthCollector {
    private static final Pattern REPO =
            Pattern.compile(
                    "^https://github\\.com/([A-Za-z0-9-]+)/([A-Za-z0-9_.-]+?)/?$",
                    Pattern.CASE_INSENSITIVE);
    private final GitHubClient github;

    public RepoHealthVO collect(String repoUrl) {
        var match = REPO.matcher(repoUrl == null ? "" : repoUrl.trim());
        if (!match.matches() || match.group(2).equals(".") || match.group(2).equals(".."))
            throw new BusinessException(422, "请提供 GitHub 仓库主页链接，例如 https://github.com/owner/repo");
        String owner = match.group(1), repo = match.group(2);
        String path = "/repos/" + owner + "/" + repo;
        var report = new RepoHealthVO();
        report.setRepoUrl("https://github.com/" + owner + "/" + repo);
        report.setCapturedAt(Instant.now().toString());
        report.getLimitations().add("每类仅采集第一页；Issue/PR 最多各 20 条，Actions run 最多 10 条。数量不是全量统计。");
        report.getLimitations().add("GitHub 多次请求不是原子快照；Actions run 不等于全部 CI 检查，也不能据此判断可合并。");
        // 仓库元数据是身份边界：失败时整次采集失败，避免把错误仓库的数据拼成报告。
        JsonNode metadata = github.get(path).body();
        if (!metadata.path("full_name").asText().equalsIgnoreCase(owner + "/" + repo))
            throw new BusinessException(502, "GitHub 返回的仓库身份不匹配。");
        report.setDefaultBranch(metadata.path("default_branch").asText(""));
        if (report.getDefaultBranch().isBlank())
            throw new BusinessException(502, "GitHub 未返回默认分支。");

        // 三类列表独立采集：某一项 403/超时不抹掉其余可用证据。
        try {
            var page = github.get(path + "/issues?state=open&per_page=20");
            if (!page.body().isArray()) throw new BusinessException(502, "Issue 列表无效。");
            report.setIssuesHasMore(page.hasNext());
            for (JsonNode row : page.body()) {
                // GitHub 的 Issues API 也返回 PR，必须排除 pull_request 字段。
                if (row.has("pull_request")) continue;
                var item = new RepoHealthVO.Item();
                item.setNumber(row.path("number").asLong());
                item.setTitle(row.path("title").asText(""));
                item.setUrl(report.getRepoUrl() + "/issues/" + item.getNumber());
                report.getIssues().add(item);
            }
            report.setIssueSampleCount(report.getIssues().size());
        } catch (BusinessException e) {
            report.getWarnings().add("开放 Issue 采集失败（HTTP " + e.getStatus() + "）。");
        }
        try {
            var page = github.get(path + "/pulls?state=open&per_page=20");
            if (!page.body().isArray()) throw new BusinessException(502, "PR 列表无效。");
            report.setPrsHasMore(page.hasNext());
            for (JsonNode row : page.body()) {
                var item = new RepoHealthVO.Item();
                item.setNumber(row.path("number").asLong());
                item.setTitle(row.path("title").asText(""));
                item.setUrl(report.getRepoUrl() + "/pull/" + item.getNumber());
                report.getPrs().add(item);
            }
            report.setPrSampleCount(report.getPrs().size());
        } catch (BusinessException e) {
            report.getWarnings().add("开放 PR 采集失败（HTTP " + e.getStatus() + "）。");
        }
        try {
            // 默认分支来自 GitHub 元数据，编码后才用于查询参数。
            String branch =
                    java.net.URLEncoder.encode(
                            report.getDefaultBranch(), java.nio.charset.StandardCharsets.UTF_8);
            var page = github.get(path + "/actions/runs?branch=" + branch + "&per_page=10");
            JsonNode rows = page.body().path("workflow_runs");
            if (!rows.isArray()) throw new BusinessException(502, "Actions 列表无效。");
            report.setRunsHasMore(
                    page.hasNext() || page.body().path("total_count").asInt(0) > rows.size());
            for (JsonNode row : rows) {
                var run = new RepoHealthVO.Run();
                run.setId(row.path("id").asLong());
                run.setName(row.path("name").asText(""));
                run.setStatus(row.path("status").asText(""));
                run.setConclusion(row.path("conclusion").asText(""));
                run.setHeadSha(row.path("head_sha").asText(""));
                run.setUrl(report.getRepoUrl() + "/actions/runs/" + run.getId());
                report.getRuns().add(run);
            }
            report.setRunSampleCount(report.getRuns().size());
        } catch (BusinessException e) {
            report.getWarnings().add("Actions 运行采集失败（HTTP " + e.getStatus() + "）。");
        }
        report.setStatus(report.getWarnings().isEmpty() ? "available" : "partial");
        report.setSummary(
                "本次有限采样：开放 Issue "
                        + report.getIssueSampleCount()
                        + " 条、开放 PR "
                        + report.getPrSampleCount()
                        + " 条、默认分支近期 Actions 运行 "
                        + report.getRunSampleCount()
                        + " 条。"
                        + (report.getWarnings().isEmpty() ? "" : "部分来源不可用，不能将缺失项视为零。"));
        return report;
    }
}
