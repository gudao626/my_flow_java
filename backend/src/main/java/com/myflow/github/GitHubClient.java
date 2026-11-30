package com.myflow.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.myflow.common.*;
import com.myflow.config.FlowConfig;
import com.myflow.exception.BusinessException;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;

@Component
public class GitHubClient {
    public record Result(JsonNode body, boolean hasNext) {}

    private final FlowConfig config;
    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public GitHubClient(FlowConfig config) {
        this.config = config;
    }

    public Result get(String path) {
        try {
            // 目标主机固定。工具参数只能描述 GitHub 对象，不能指定任意网络地址。
            var builder =
                    HttpRequest.newBuilder(URI.create("https://api.github.com" + path))
                            .timeout(Duration.ofSeconds(10))
                            .header("Accept", "application/vnd.github+json")
                            .header("User-Agent", "myflow-java");
            if (!config.githubToken.isBlank())
                builder.header("Authorization", "Bearer " + config.githubToken);
            var response = http.send(builder.GET().build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400)
                throw new BusinessException(response.statusCode(), "GitHub request failed");
            return new Result(
                    Jsons.parse(response.body()),
                    response.headers().firstValue("Link").orElse("").contains("rel=\"next\""));
        } catch (HttpTimeoutException e) {
            throw new BusinessException(504, "GitHub request timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(503, "Request interrupted");
        } catch (java.io.IOException e) {
            throw new BusinessException(502, "GitHub connection failed");
        }
    }
}
