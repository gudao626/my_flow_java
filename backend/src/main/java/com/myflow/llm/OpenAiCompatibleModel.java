package com.myflow.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.myflow.common.*;
import com.myflow.config.FlowConfig;
import com.myflow.exception.BusinessException;
import com.myflow.exception.BusinessException.Kind;

import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;

@Service
public class OpenAiCompatibleModel implements ChatModel {
    private final FlowConfig config;
    private final HttpClient client =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public OpenAiCompatibleModel(FlowConfig config) {
        this.config = config;
    }

    @Override
    public ObjectNode complete(ArrayNode messages, ArrayNode tools, boolean disableTools) {
        if (config.llmBaseUrl.isBlank() || config.llmApiKey.isBlank() || config.llmModel.isBlank())
            throw new BusinessException(
                    503,
                    Kind.MODEL_CONFIGURATION_INVALID,
                    "请在项目 .env 中配置 LLM_BASE_URL、LLM_API_KEY 和 LLM_MODEL，并重启服务。");
        ObjectNode payload = Jsons.obj().put("model", config.llmModel);
        payload.set("messages", messages);
        if (tools != null && !tools.isEmpty()) {
            payload.set("tools", tools);
            if (disableTools) payload.put("tool_choice", "none");
        }
        try {
            URI endpoint = URI.create(config.llmBaseUrl + "/chat/completions");
            if (!"https".equals(endpoint.getScheme()) && !"http".equals(endpoint.getScheme()))
                throw new BusinessException(
                        503, Kind.MODEL_CONFIGURATION_INVALID, "模型地址必须使用 http 或 https。");
            if ("api.deepseek.com".equals(endpoint.getHost()))
                payload.set("thinking", Jsons.obj().put("type", "disabled"));
            var request =
                    HttpRequest.newBuilder(endpoint)
                            .timeout(Duration.ofSeconds(30))
                            .header("Authorization", "Bearer " + config.llmApiKey)
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(payload.toString()))
                            .build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400)
                throw new BusinessException(
                        502,
                        Kind.MODEL_UPSTREAM_UNAVAILABLE,
                        "模型服务返回 HTTP " + response.statusCode());
            JsonNode parsed;
            try {
                parsed = Jsons.parse(response.body());
            } catch (BusinessException invalidJson) {
                throw new BusinessException(502, Kind.MODEL_OUTPUT_INVALID, "模型服务返回了无效 JSON。");
            }
            JsonNode message = parsed.path("choices").path(0).path("message");
            if (!message.isObject())
                throw new BusinessException(502, Kind.MODEL_OUTPUT_INVALID, "模型响应缺少 message。");
            return (ObjectNode) message;
        } catch (HttpTimeoutException e) {
            throw new BusinessException(504, Kind.MODEL_UPSTREAM_UNAVAILABLE, "模型服务请求超时。");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(503, Kind.MODEL_UPSTREAM_UNAVAILABLE, "请求被中断。");
        } catch (java.io.IOException e) {
            throw new BusinessException(502, Kind.MODEL_UPSTREAM_UNAVAILABLE, "无法连接模型服务。");
        } catch (IllegalArgumentException e) {
            throw new BusinessException(503, Kind.MODEL_CONFIGURATION_INVALID, "模型地址或配置无效。");
        }
    }

    public static String reply(ObjectNode message) {
        String content = message.path("content").asText("");
        if (content.isBlank())
            throw new BusinessException(502, Kind.MODEL_OUTPUT_INVALID, "模型没有返回有效文本。");
        return content;
    }
}
