package com.myflow.utils;

import com.myflow.config.FlowConfig;

import java.util.List;

/** CI 日志和 Issue 文本共用基础脱敏；不能保证识别所有敏感数据。 */
public final class TextSanitizer {
    private TextSanitizer() {}

    public static String redact(String text, FlowConfig config) {
        String result = text.replaceAll("\\x1B\\[[0-?]*[ -/]*[@-~]", "");
        for (String secret : List.of(config.githubToken, config.llmApiKey))
            if (!secret.isBlank()) result = result.replace(secret, "[REDACTED]");
        return result.replaceAll("(?i)(Bearer\\s+)[A-Za-z0-9._-]+", "$1[REDACTED]")
                .replaceAll(
                        "(gh[pousr]_[A-Za-z0-9_]+|github_pat_[A-Za-z0-9_]+|sk-[A-Za-z0-9_-]+)",
                        "[REDACTED]");
    }
}
