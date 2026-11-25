package com.myflow.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.myflow.config.FlowConfig;
import com.myflow.exception.BusinessException;
import com.myflow.vo.CiEvidenceVO;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class CiEvidenceCollector {
    public static final int MAX_EXCERPTS = 8;
    private static final Pattern JOB =
            Pattern.compile(
                    "/([a-zA-Z0-9-]+)/([a-zA-Z0-9_.-]+)/actions/runs/([1-9][0-9]{0,18})/job/([1-9][0-9]{0,18})/?");
    private static final Pattern ERROR =
            Pattern.compile(
                    "(?i)(\\[error\\]|::error|exception|fatal|error:|failed|failure|assertionerror|cannot"
                        + " find|not found)");
    private final GitHubClient github;
    private final CiLogClient logs;
    private final FlowConfig config;

    public record Job(String owner, String repo, String runId, String jobId) {
        public String path() {
            return "/repos/" + owner + "/" + repo + "/actions/jobs/" + jobId;
        }

        public String url() {
            return "https://github.com/"
                    + owner
                    + "/"
                    + repo
                    + "/actions/runs/"
                    + runId
                    + "/job/"
                    + jobId;
        }
    }

    public static Job parse(String value) {
        try {
            URI uri = URI.create(value.trim());
            var match = JOB.matcher(uri.getRawPath());
            if (!"https".equals(uri.getScheme())
                    || !"github.com".equalsIgnoreCase(uri.getRawAuthority())
                    || !match.matches()
                    || Set.of(".", "..").contains(match.group(2)))
                throw new IllegalArgumentException();
            return new Job(match.group(1), match.group(2), match.group(3), match.group(4));
        } catch (Exception exception) {
            throw new BusinessException(
                    422, "请输入 https://github.com/owner/repo/actions/runs/编号/job/编号");
        }
    }

    public CiEvidenceVO collect(String url) {
        Job job = parse(url);
        CiEvidenceVO evidence = new CiEvidenceVO();
        evidence.setSourceUrl(job.url());
        evidence.getLimitations().add("只分析一个 Job 的有限日志片段，结论是待验证假设，不执行修复或重新运行 CI。");
        JsonNode data;
        try {
            data = github.get(job.path()).body();
        } catch (BusinessException exception) {
            evidence.setLogStatus("unavailable");
            evidence.getLimitations().add("Job 信息不可用，HTTP " + exception.getStatus());
            return evidence;
        }
        if (!job.jobId().equals(data.path("id").asText())
                || !job.runId().equals(data.path("run_id").asText())
                || !data.path("head_sha").asText().matches("[a-fA-F0-9]{40}")) {
            throw new BusinessException(502, "Job 编号、Run 编号或提交 SHA 校验失败。");
        }
        evidence.setHeadSha(data.path("head_sha").asText());
        evidence.setJobName(data.path("name").asText());
        evidence.setStatus(data.path("status").asText());
        evidence.setConclusion(data.path("conclusion").asText());
        if (!"completed".equals(evidence.getStatus())
                || !Set.of("failure", "timed_out", "startup_failure")
                        .contains(evidence.getConclusion())) return evidence;
        try {
            CiLogClient.Download download = logs.download(job.path() + "/logs");
            String cleaned = redact(download.text());
            evidence.setExcerpts(extract(cleaned));
            evidence.setLogStatus(
                    download.truncated() ? "truncated" : cleaned.isBlank() ? "empty" : "available");
            if (download.truncated()) evidence.getLimitations().add("日志仅读取前 256 KiB，错误可能位于未读取部分。");
            evidence.getLimitations().add("片段通过错误关键词启发式选择，未匹配到时使用已读取日志的尾部；可能遗漏真正根因。");
            evidence.getLimitations().add("已屏蔽已配置密钥及常见 Token 形式，不能保证识别所有敏感数据。");
        } catch (BusinessException exception) {
            evidence.setLogStatus("unavailable");
            evidence.getLimitations().add("日志不可用，可能是权限不足、已过期、网络异常或下载主机不受支持。");
        }
        return evidence;
    }

    String redact(String text) {
        String result = text.replaceAll("\\x1B\\[[0-?]*[ -/]*[@-~]", "");
        for (String secret : List.of(config.githubToken, config.llmApiKey))
            if (!secret.isBlank()) result = result.replace(secret, "[REDACTED]");
        return result.replaceAll("(?i)(Bearer\\s+)[A-Za-z0-9._-]+", "$1[REDACTED]")
                .replaceAll(
                        "(gh[pousr]_[A-Za-z0-9_]+|github_pat_[A-Za-z0-9_]+|sk-[A-Za-z0-9_-]+)",
                        "[REDACTED]");
    }

    public static List<CiEvidenceVO.Excerpt> extract(String text) {
        if (text.isBlank()) return List.of();
        String[] lines = text.split("\\R", -1);
        List<CiEvidenceVO.Excerpt> result = new ArrayList<>();
        int covered = -1;
        for (int index = 0; index < lines.length && result.size() < MAX_EXCERPTS; index++) {
            if (index <= covered || !ERROR.matcher(lines[index]).find()) continue;
            int start = Math.max(0, index - 2), end = Math.min(lines.length, index + 3);
            result.add(excerpt(result.size() + 1, start, end, lines));
            covered = end - 1;
        }
        if (result.isEmpty())
            result.add(excerpt(1, Math.max(0, lines.length - 10), lines.length, lines));
        return result;
    }

    private static CiEvidenceVO.Excerpt excerpt(int number, int start, int end, String[] lines) {
        String text = String.join("\n", Arrays.copyOfRange(lines, start, end));
        CiEvidenceVO.Excerpt result = new CiEvidenceVO.Excerpt();
        result.setId("E" + number);
        result.setStartLine(start + 1);
        result.setText(text.substring(0, Math.min(text.length(), 1500)));
        return result;
    }
}
