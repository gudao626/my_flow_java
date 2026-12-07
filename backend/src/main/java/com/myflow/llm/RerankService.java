package com.myflow.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.myflow.common.Jsons;
import com.myflow.config.FlowConfig;
import com.myflow.vo.KnowledgeSearchVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 可选的模型重排 Provider；未配置或失败时返回空结果，由调用方使用本地规则重排。 */
@Service
@Slf4j
public class RerankService {
    private final FlowConfig config;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    public RerankService(FlowConfig config) {
        this.config = config;
    }

    public boolean remoteEnabled() {
        return !config.rerankBaseUrl.isBlank()
                && !config.rerankApiKey.isBlank()
                && !config.rerankModel.isBlank();
    }

    public String mode() {
        return remoteEnabled() ? "remote_model_or_compatible" : "local_metadata_rule";
    }

    public Map<String, Double> rerank(String query, List<KnowledgeSearchVO.Hit> candidates) {
        if (!remoteEnabled() || candidates.isEmpty()) return Map.of();
        try {
            var payload = Jsons.obj().put("model", config.rerankModel).put("query", query).put("top_n", candidates.size());
            var documents = Jsons.MAPPER.createArrayNode();
            candidates.forEach(hit -> documents.add(hit.getContent() == null ? "" : hit.getContent()));
            payload.set("documents", documents);
            URI endpoint = URI.create(config.rerankBaseUrl + "/rerank");
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(30))
                    .header("Authorization", "Bearer " + config.rerankApiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload.toString())).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) throw new IllegalStateException("HTTP " + response.statusCode());
            JsonNode results = Jsons.parse(response.body()).path("results");
            if (!results.isArray()) throw new IllegalStateException("results 缺失");
            Map<String, Double> scores = new LinkedHashMap<>();
            for (JsonNode item : results) {
                int index = item.path("index").asInt(-1);
                if (index >= 0 && index < candidates.size())
                    scores.put(key(candidates.get(index)), item.path("relevance_score").asDouble(0));
            }
            return scores;
        } catch (Exception exception) {
            log.warn("Rerank provider unavailable; fallback to local metadata rule");
            return Map.of();
        }
    }

    private String key(KnowledgeSearchVO.Hit hit) {
        return hit.getDocumentId() + ":" + hit.getChunkIndex();
    }
}
