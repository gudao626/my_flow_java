package com.myflow.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.myflow.common.Jsons;
import com.myflow.exception.BusinessException;

/** 模型请求前的字符预算；不是供应商 Tokenizer，必须明确记录估算边界。 */
public final class ContextBudgeter {
    public static final int MAX_MESSAGE_CHARS = 32000;
    private static final int TOOL_PREVIEW_CHARS = 4000;
    private static final int TIGHT_TOOL_PREVIEW_CHARS = 1000;

    private ContextBudgeter() {}

    public record Result(
            int historyMessagesDropped,
            int toolResultsTruncated,
            int modelInputChars,
            int historyMessagesRemaining) {}

    public static Result prepare(ArrayNode messages, int historyMessages) {
        int history = historyMessages, dropped = 0;
        // 历史只出现在 system 后；按最旧的一轮（user + assistant）一起删除。
        while (size(messages) > MAX_MESSAGE_CHARS && history > 0) {
            int count = Math.min(2, history);
            for (int i = 0; i < count; i++) messages.remove(1);
            history -= count;
            dropped += count;
        }
        // 工具正文可能很长；保留 tool_call_id 和消息结构，只替换 content。
        trimToolResults(messages, TOOL_PREVIEW_CHARS);
        if (size(messages) > MAX_MESSAGE_CHARS) trimToolResults(messages, TIGHT_TOOL_PREVIEW_CHARS);
        int length = size(messages);
        if (length > MAX_MESSAGE_CHARS)
            throw new BusinessException(422, "本轮模型上下文超过本地字符预算，请缩短问题或减少证据范围。");
        int truncated = 0;
        for (JsonNode item : messages)
            if ("tool".equals(item.path("role").asText())
                    && item.path("content").asText("").contains("\"context_truncated\":true"))
                truncated++;
        return new Result(dropped, truncated, length, history);
    }

    private static void trimToolResults(ArrayNode messages, int maxPreview) {
        for (JsonNode item : messages) {
            if (!"tool".equals(item.path("role").asText()) || !(item instanceof ObjectNode tool))
                continue;
            String content = item.path("content").asText("");
            if (content.length() <= maxPreview) continue;
            // 二次收紧时读取第一次包装的预览，保留原始长度，避免把包装再套一层。
            int original = content.length();
            String preview = content;
            try {
                JsonNode old = Jsons.MAPPER.readTree(content);
                if (old.path("context_truncated").asBoolean(false)) {
                    original = old.path("original_chars").asInt(original);
                    preview = old.path("preview").asText("");
                }
            } catch (Exception ignored) {
                // 工具可能返回普通文本；它同样需要有界且显式标注截断。
            }
            if (preview.length() <= maxPreview) continue;
            ObjectNode bounded =
                    Jsons.obj()
                            .put("context_truncated", true)
                            .put("original_chars", original)
                            .put("preview", preview.substring(0, maxPreview))
                            .put(
                                    "warning",
                                    "Only a prefix is available; do not treat this as complete"
                                        + " evidence.");
            tool.put("content", bounded.toString());
        }
    }

    private static int size(ArrayNode messages) {
        // 包含 JSON 协议开销与转义字符，比只数正文更接近实际发送体积。
        return messages.toString().length();
    }
}
