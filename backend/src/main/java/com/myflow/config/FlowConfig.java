package com.myflow.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** 配置留在服务端。不要给这个类生成包含密钥的 toString。 */
@Component
public class FlowConfig {
    public final String llmBaseUrl, llmApiKey, llmModel, githubToken;
    public final String embeddingBaseUrl, embeddingApiKey, embeddingModel;
    public final String rerankBaseUrl, rerankApiKey, rerankModel;

    /** 测试和本地组件可继续使用四参数构造；Embedding 默认走本地哈希基线。 */
    public FlowConfig(
            String url, String key, String model, String token) {
        this(url, key, model, token, "", "", "", "", "", "");
    }

    @Autowired
    public FlowConfig(
            @Value("${myflow.llm-base-url}") String url,
            @Value("${myflow.llm-api-key}") String key,
            @Value("${myflow.llm-model}") String model,
            @Value("${myflow.github-token}") String token,
            @Value("${myflow.embedding-base-url:}") String embeddingUrl,
            @Value("${myflow.embedding-api-key:}") String embeddingKey,
            @Value("${myflow.embedding-model:}") String embeddingModel,
            @Value("${myflow.rerank-base-url:}") String rerankUrl,
            @Value("${myflow.rerank-api-key:}") String rerankKey,
            @Value("${myflow.rerank-model:}") String rerankModel) {
        this.llmBaseUrl = url.trim().replaceAll("/+$", "");
        this.llmApiKey = key.trim();
        this.llmModel = model.trim();
        this.githubToken = token.trim();
        this.embeddingBaseUrl = embeddingUrl.trim().replaceAll("/+$", "");
        this.embeddingApiKey = embeddingKey.trim();
        this.embeddingModel = embeddingModel.trim();
        this.rerankBaseUrl = rerankUrl.trim().replaceAll("/+$", "");
        this.rerankApiKey = rerankKey.trim();
        this.rerankModel = rerankModel.trim();
    }
}
