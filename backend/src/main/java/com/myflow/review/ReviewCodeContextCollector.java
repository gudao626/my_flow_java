package com.myflow.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.myflow.common.Jsons;
import com.myflow.exception.BusinessException;
import com.myflow.github.GitHubTools;
import com.myflow.github.RepoCodeCollector;
import com.myflow.vo.RepoCodeVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/** PR diff 旁的有限源码上下文；只读 head 提交，不改变 patch 引用校验规则。 */
@Component
@RequiredArgsConstructor
public class ReviewCodeContextCollector {
    private static final Pattern HUNK = Pattern.compile("(?m)^@@ -[0-9]+(?:,[0-9]+)? \\+([0-9]+)(?:,[0-9]+)? @@");
    private final RepoCodeCollector code;

    public void enrich(ObjectNode context) {
        ObjectNode extra = Jsons.obj();
        ArrayNode items = extra.putArray("items");
        int attempted = 0, failures = 0;
        var pr = GitHubTools.parsePr(context.path("source_url").asText());
        String repoUrl = "https://github.com/" + pr.owner() + "/" + pr.repo();
        String head = context.path("head_sha").asText();
        for (JsonNode file : context.path("files").path("items")) {
            if (attempted >= 2) break;
            if (!"provided".equals(file.path("patch_status").asText())
                    || "removed".equals(file.path("status").asText())) continue;
            String path = file.path("filename").asText("");
            var hunk = HUNK.matcher(file.path("patch").asText(""));
            if (path.isBlank() || !hunk.find()) continue;
            attempted++;
            int start;
            try { start = Math.max(1, Integer.parseInt(hunk.group(1)) - 8); }
            catch (NumberFormatException e) { failures++; continue; }
            try {
                RepoCodeVO source = code.read(repoUrl, path, head, start);
                ObjectNode entry = Jsons.obj().put("filename", path)
                        .put("start_line", source.getStartLine());
                ArrayNode lines = entry.putArray("lines");
                // 模型最多额外看到两份文件各 24 行，报告仍需引用 diff 原文。
                int end = Math.min(24, source.getLines().size());
                for (int i = 0; i < end; i++) {
                    var line = source.getLines().get(i);
                    lines.add(Jsons.obj().put("number", line.getNumber())
                            .put("text", line.getText().substring(0, Math.min(160, line.getText().length()))));
                }
                entry.put("end_line", end == 0 ? start : source.getLines().get(end - 1).getNumber());
                String baseUrl = source.getSourceUrl().replaceFirst("#L[0-9]+-L[0-9]+$", "");
                entry.put("source_url", baseUrl + "#L" + start + "-L" + entry.path("end_line").asInt());
                items.add(entry);
            } catch (BusinessException e) {
                // 代码上下文是辅助证据；缺失不能使已取得的 PR diff 和 CI 一同失败。
                failures++;
            }
        }
        extra.put("status", attempted == 0 ? "not_attempted"
                : failures == 0 ? "available" : items.isEmpty() ? "unavailable" : "partial");
        extra.put("attempted_files", attempted);
        extra.put("returned_files", items.size());
        context.set("code_context", extra);
    }
}
