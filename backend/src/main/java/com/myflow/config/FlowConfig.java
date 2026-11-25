package com.myflow.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 配置留在服务端。不要给这个类生成包含密钥的 toString。 */
@Component
public class FlowConfig {
    public final String llmBaseUrl, llmApiKey, llmModel, githubToken, database;

    public FlowConfig(
            @Value("${myflow.llm-base-url}") String url,
            @Value("${myflow.llm-api-key}") String key,
            @Value("${myflow.llm-model}") String model,
            @Value("${myflow.github-token}") String token,
            @Value("${myflow.database}") String database) {
        this.llmBaseUrl = url.trim().replaceAll("/+$", "");
        this.llmApiKey = key.trim();
        this.llmModel = model.trim();
        this.githubToken = token.trim();
        this.database = database;
    }
}
