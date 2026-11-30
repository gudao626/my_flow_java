package com.myflow.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.myflow.config.FlowConfig;
import com.myflow.exception.BusinessException;
import com.myflow.utils.TextSanitizer;
import com.myflow.vo.IssueTriageVO;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** 只读 Issue 元数据，供专用分诊接口和聊天工具共用，不在这里调用模型。 */
@Component
@RequiredArgsConstructor
public class IssueEvidenceCollector {
    public static final int MAX_BODY_CHARS = 8000;
    private static final Pattern ISSUE =
            Pattern.compile("/([a-zA-Z0-9-]+)/([a-zA-Z0-9_.-]+)/issues/([1-9][0-9]{0,17})/?");
    private final GitHubClient github;
    private final FlowConfig config;

    public record Issue(String owner, String repo, long number) {
        public String path() {
            return "/repos/" + owner + "/" + repo + "/issues/" + number;
        }

        public String url() {
            return "https://github.com/" + owner + "/" + repo + "/issues/" + number;
        }
    }

    public static Issue parse(String value) {
        try {
            URI uri = URI.create(value.trim());
            var match = ISSUE.matcher(uri.getRawPath());
            if (!"https".equals(uri.getScheme())
                    || !"github.com".equalsIgnoreCase(uri.getRawAuthority())
                    || !match.matches()
                    || Set.of(".", "..").contains(match.group(2)))
                throw new IllegalArgumentException();
            return new Issue(match.group(1), match.group(2), Long.parseLong(match.group(3)));
        } catch (Exception exception) {
            throw new BusinessException(422, "请输入 https://github.com/owner/repo/issues/编号");
        }
    }

    public IssueTriageVO.Evidence collect(String url) {
        Issue issue = parse(url);
        var evidence = new IssueTriageVO.Evidence();
        evidence.setSourceUrl(issue.url());
        evidence.setIssueNumber(issue.number());
        evidence.setFetchedAt(Instant.now().toString());
        evidence.getLimitations().add("仅读取一次 Issue 元数据，不读取评论、完整代码或项目文档；报告不代表当前状态。");
        evidence.getLimitations().add("分类、优先级和复杂度是待人工确认的建议，不自动打标签、分配负责人或关闭 Issue。");
        evidence.getLimitations().add("仅展示已有负责人，未根据代码归属推荐人员；基础脱敏不能识别所有敏感信息。");
        JsonNode data;
        try {
            data = github.get(issue.path()).body();
        } catch (BusinessException exception) {
            evidence.getLimitations().add("Issue 信息不可用，HTTP " + exception.getStatus());
            return evidence;
        }
        // GitHub 的 issues API 也可能返回 PR；必须在模型分析前拒绝这种对象。
        if (data.has("pull_request")) throw new BusinessException(422, "该编号对应 PR，请使用 PR 审查页面。");
        if (data.path("number").asLong(-1) != issue.number()
                || !Set.of("open", "closed").contains(data.path("state").asText()))
            throw new BusinessException(502, "Issue 编号或状态校验失败。");
        evidence.setState(data.path("state").asText());
        evidence.setIssueUpdatedAt(data.path("updated_at").asText(""));
        String title = clean(data.path("title").asText(""));
        String body = clean(data.path("body").asText(""));
        evidence.setTitle(limit(title, 300));
        evidence.setBodyTruncated(body.length() > MAX_BODY_CHARS);
        if (title.length() > 300) evidence.getLimitations().add("标题只读取前 300 个字符。");
        if (evidence.isBodyTruncated()) evidence.getLimitations().add("正文只提供前 8000 个字符，可能遗漏信息。");
        addSource(evidence.getSources(), "title", evidence.getTitle());
        addSource(evidence.getSources(), "body", limit(body, MAX_BODY_CHARS));
        for (JsonNode label : data.path("labels")) {
            if (evidence.getLabels().size() >= 20) break;
            evidence.getLabels()
                    .add(
                            limit(
                                    clean(
                                            label.isTextual()
                                                    ? label.asText()
                                                    : label.path("name").asText()),
                                    100));
        }
        for (JsonNode assignee : data.path("assignees")) {
            if (evidence.getAssignees().size() >= 20) break;
            evidence.getAssignees().add(limit(clean(assignee.path("login").asText()), 100));
        }
        evidence.getLimitations().add("标签和已有负责人最多各展示 20 项；没有执行代码验证 Issue 中的描述。");
        evidence.setStatus("available");
        return evidence;
    }

    private String clean(String value) {
        return TextSanitizer.redact(value, config).strip();
    }

    private static void addSource(List<IssueTriageVO.Source> sources, String kind, String text) {
        // 引文最少三个字符；过短的文本不作为可引用证据。
        if (text.length() < 3) return;
        var source = new IssueTriageVO.Source();
        source.setId("E" + (sources.size() + 1));
        source.setKind(kind);
        source.setText(text);
        sources.add(source);
    }

    private static String limit(String text, int max) {
        int end = Math.min(text.length(), max);
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) end--;
        return text.substring(0, end);
    }
}
