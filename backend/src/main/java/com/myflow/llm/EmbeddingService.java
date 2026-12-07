package com.myflow.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.myflow.common.Jsons;
import com.myflow.config.FlowConfig;
import com.myflow.utils.KnowledgeEmbedding;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Embedding Provider 门面：配置了 OpenAI 兼容接口就使用真实 Embedding，否则使用本地哈希基线。
 * 业务层只依赖 embed/embedBatch，不关心供应商协议；切换 Provider 不会改 RRF 和重排代码。
 */
@Service
@Slf4j
public class EmbeddingService {
    private final FlowConfig config;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8)).build();

    public EmbeddingService(FlowConfig config) {
        this.config = config;
    }

    public boolean remoteEnabled() {
        return !config.embeddingBaseUrl.isBlank()
                && !config.embeddingApiKey.isBlank()
                && !config.embeddingModel.isBlank();
    }

    public String mode() {
        return remoteEnabled() ? "openai_compatible" : "local_hash_baseline";
    }

    public double[] embed(String text) {
        return embedBatch(List.of(text == null ? "" : text)).get(0);
    }

    public List<double[]> embedBatch(List<String> texts) {
        if (texts.isEmpty()) return List.of();
        if (!remoteEnabled()) return texts.stream().map(KnowledgeEmbedding::encode).toList();
        try {
            return remoteEmbed(texts);
        } catch (RuntimeException exception) {
            // Embedding 属于增强召回链路，暂时不可用时回退本地编码，不阻断文档导入。
            log.warn("Embedding provider unavailable; fallback to local hash vectors");
            return texts.stream().map(KnowledgeEmbedding::encode).toList();
        }
    }

    private List<double[]> remoteEmbed(List<String> texts) {
        var payload = Jsons.obj().put("model", config.embeddingModel);
        var input = Jsons.MAPPER.createArrayNode();
        texts.forEach(input::add);
        payload.set("input", input);
        URI endpoint = URI.create(config.embeddingBaseUrl + "/embeddings");
        if (!"http".equals(endpoint.getScheme()) && !"https".equals(endpoint.getScheme()))
            throw new IllegalArgumentException("Embedding 地址必须使用 http 或 https");
        var request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + config.embeddingApiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString()))
                .build();
        try {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) throw new IllegalStateException("HTTP " + response.statusCode());
            JsonNode data = Jsons.parse(response.body()).path("data");
            if (!data.isArray() || data.size() != texts.size()) throw new IllegalStateException("data 数量不匹配");
            var ordered = new ArrayList<JsonNode>();
            data.forEach(ordered::add);
            ordered.sort(Comparator.comparingInt(node -> node.path("index").asInt(0)));
            var result = new ArrayList<double[]>();
            for (JsonNode item : ordered) {
                JsonNode values = item.path("embedding");
                if (!values.isArray() || values.isEmpty()) throw new IllegalStateException("embedding 为空");
                double[] vector = new double[values.size()];
                for (int i = 0; i < values.size(); i++) vector[i] = values.get(i).asDouble();
                result.add(vector);
            }
            return result;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Embedding 请求被中断", exception);
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Embedding 请求失败", exception);
        }
    }
}
