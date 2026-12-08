package com.myflow.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.myflow.common.*;
import com.myflow.common.Jsons;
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

    /** 唯一开放的 GitHub 写操作：对已校验的 Issue 发布评论，绝不接受任意 URL。 */
    public long postIssueComment(IssueEvidenceCollector.Issue issue, String body) {
        if (config.githubToken.isBlank())
            throw new BusinessException(503, "GITHUB_TOKEN 未配置，禁止发布评论。");
        String path = issue.path() + "/comments";
        try {
            var request =
                    HttpRequest.newBuilder(URI.create("https://api.github.com" + path))
                            .timeout(Duration.ofSeconds(30))
                            .header("Accept", "application/vnd.github+json")
                            .header("User-Agent", "myflow-java")
                            .header("Authorization", "Bearer " + config.githubToken)
                            .header("Content-Type", "application/json")
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            Jsons.obj().put("body", body).toString()))
                            .build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 201)
                throw new BusinessException(
                        502, "GitHub 评论发布未返回 201，HTTP " + response.statusCode());
            long id = Jsons.parse(response.body()).path("id").asLong(0);
            if (id <= 0) throw new BusinessException(502, "GitHub 评论响应缺少有效编号。");
            return id;
        } catch (HttpTimeoutException e) {
            throw new BusinessException(504, "GitHub 评论发布超时，结果待核对。");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(503, "GitHub 评论发布中断，结果待核对。");
        } catch (java.io.IOException e) {
            throw new BusinessException(502, "GitHub 评论发布网络结果待核对。");
        }
    }
}
