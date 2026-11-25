package com.myflow.github;

import com.myflow.config.FlowConfig;
import com.myflow.exception.BusinessException;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;

/** Job 日志接口先返回 302，再到受信任的存储地址下载；第二次请求不携带 Token。 */
@Component
@RequiredArgsConstructor
public class CiLogClient {
    public static final int MAX_LOG_BYTES = 256 * 1024;

    public record Download(String text, boolean truncated) {}

    private final FlowConfig config;
    private final HttpClient client =
            HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .connectTimeout(Duration.ofSeconds(10))
                    .build();

    public Download download(String path) {
        HttpRequest.Builder api =
                HttpRequest.newBuilder(URI.create("https://api.github.com" + path))
                        .timeout(Duration.ofSeconds(15))
                        .header("User-Agent", "myflow-java");
        if (!config.githubToken.isBlank())
            api.header("Authorization", "Bearer " + config.githubToken);
        HttpResponse<Void> response =
                send(api.GET().build(), HttpResponse.BodyHandlers.discarding());
        if (response.statusCode() != 302)
            throw new BusinessException(502, "日志下载入口不可用，HTTP " + response.statusCode());
        URI location;
        try {
            location = URI.create(response.headers().firstValue("Location").orElse(""));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(502, "日志下载地址无效。");
        }
        if (!allowedDownload(location)) throw new BusinessException(502, "日志下载地址不在允许范围内。");

        // 不复制上一个请求的 Authorization，也不自动跟随后续重定向。
        HttpRequest file =
                HttpRequest.newBuilder(location).timeout(Duration.ofSeconds(20)).GET().build();
        HttpResponse<Download> log = send(file, ignored -> new LimitedSubscriber());
        if (log.statusCode() != 200) throw new BusinessException(502, "日志文件不可用，可能已过期或没有权限。");
        return log.body();
    }

    public static boolean allowedDownload(URI uri) {
        String host = uri.getHost();
        return "https".equals(uri.getScheme())
                && uri.getRawUserInfo() == null
                && (uri.getPort() == -1 || uri.getPort() == 443)
                && host != null
                && host.endsWith(".blob.core.windows.net");
    }

    private <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
        CompletableFuture<HttpResponse<T>> future = client.sendAsync(request, handler);
        try {
            return future.get(25, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new BusinessException(503, "日志请求被中断。");
        } catch (ExecutionException | TimeoutException exception) {
            future.cancel(true);
            throw new BusinessException(502, "日志请求失败或超时。");
        }
    }

    /** 边接收边限流，而不是下载完整文件后再截断，避免大日志占满内存。 */
    static class LimitedSubscriber implements HttpResponse.BodySubscriber<Download> {
        private final CompletableFuture<Download> body = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private java.util.concurrent.Flow.Subscription subscription;

        public CompletionStage<Download> getBody() {
            return body;
        }

        public void onSubscribe(java.util.concurrent.Flow.Subscription value) {
            subscription = value;
            value.request(1);
        }

        public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                int count = Math.min(buffer.remaining(), MAX_LOG_BYTES - bytes.size());
                byte[] chunk = new byte[count];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
                if (buffer.hasRemaining()) {
                    subscription.cancel();
                    body.complete(new Download(bytes.toString(StandardCharsets.UTF_8), true));
                    return;
                }
            }
            subscription.request(1);
        }

        public void onError(Throwable error) {
            body.completeExceptionally(error);
        }

        public void onComplete() {
            body.complete(new Download(bytes.toString(StandardCharsets.UTF_8), false));
        }
    }
}
