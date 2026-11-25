package com.myflow.github;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.myflow.common.Jsons;
import com.myflow.config.FlowConfig;
import com.myflow.exception.BusinessException;

import org.junit.jupiter.api.*;

import java.net.URI;
import java.nio.ByteBuffer;
import java.util.List;

class CiEvidenceCollectorTest {
    private final GitHubClient github = mock(GitHubClient.class);
    private final CiLogClient logs = mock(CiLogClient.class);
    private final FlowConfig config =
            new FlowConfig("", "private-api-key", "", "private-github-token", "unused");
    private final CiEvidenceCollector collector = new CiEvidenceCollector(github, logs, config);
    private static final String URL = "https://github.com/o/r/actions/runs/123/job/456";

    private ObjectNode metadata() {
        return Jsons.obj()
                .put("id", 456)
                .put("run_id", 123)
                .put("head_sha", "a".repeat(40))
                .put("name", "Java CI")
                .put("status", "completed")
                .put("conclusion", "failure");
    }

    @Test
    void failureProducesSanitizedBoundedEvidence() {
        when(github.get(anyString())).thenReturn(new GitHubClient.Result(metadata(), false));
        when(logs.download(anyString()))
                .thenReturn(
                        new CiLogClient.Download(
                                "start\n[ERROR] private-api-key private-github-token\nend", true));
        var result = collector.collect(URL);
        Assertions.assertEquals("truncated", result.getLogStatus());
        Assertions.assertEquals("a".repeat(40), result.getHeadSha());
        Assertions.assertFalse(result.getExcerpts().get(0).getText().contains("private-api-key"));
        Assertions.assertFalse(
                result.getExcerpts().get(0).getText().contains("private-github-token"));
        Assertions.assertTrue(result.getExcerpts().get(0).getText().contains("[REDACTED]"));
    }

    @Test
    void mismatchedJobCannotBeAnalyzed() {
        when(github.get(anyString()))
                .thenReturn(new GitHubClient.Result(metadata().put("run_id", 999), false));
        Assertions.assertThrows(BusinessException.class, () -> collector.collect(URL));
        verifyNoInteractions(logs);
    }

    @Test
    void successAndPendingDoNotDownloadFailureLogs() {
        when(github.get(anyString()))
                .thenReturn(
                        new GitHubClient.Result(metadata().put("conclusion", "success"), false));
        Assertions.assertEquals("not_requested", collector.collect(URL).getLogStatus());
        verifyNoInteractions(logs);
    }

    @Test
    void unavailableLogsRemainUnavailable() {
        when(github.get(anyString())).thenReturn(new GitHubClient.Result(metadata(), false));
        when(logs.download(anyString())).thenThrow(new BusinessException(403, "denied"));
        var evidence = collector.collect(URL);
        Assertions.assertEquals("unavailable", evidence.getLogStatus());
        Assertions.assertTrue(evidence.getExcerpts().isEmpty());
    }

    @Test
    void validatesInputAndRedirectHosts() {
        Assertions.assertThrows(
                BusinessException.class,
                () -> CiEvidenceCollector.parse("https://github.com/o/r/pull/1"));
        Assertions.assertThrows(
                BusinessException.class,
                () -> CiEvidenceCollector.parse("https://evil.test/o/r/actions/runs/123/job/456"));
        Assertions.assertTrue(
                CiLogClient.allowedDownload(
                        URI.create("https://productionresult.blob.core.windows.net/a?sig=secret")));
        Assertions.assertFalse(CiLogClient.allowedDownload(URI.create("https://evil.test/logs")));
        Assertions.assertFalse(
                CiLogClient.allowedDownload(
                        URI.create("http://productionresult.blob.core.windows.net/logs")));
        Assertions.assertFalse(
                CiLogClient.allowedDownload(
                        URI.create("https://user@productionresult.blob.core.windows.net/logs")));
    }

    @Test
    void streamingDownloadCancelsAtByteLimit() {
        var subscriber = new CiLogClient.LimitedSubscriber();
        var subscription = mock(java.util.concurrent.Flow.Subscription.class);
        subscriber.onSubscribe(subscription);
        subscriber.onNext(List.of(ByteBuffer.wrap(new byte[CiLogClient.MAX_LOG_BYTES + 10])));
        var result = subscriber.getBody().toCompletableFuture().join();
        Assertions.assertTrue(result.truncated());
        Assertions.assertEquals(CiLogClient.MAX_LOG_BYTES, result.text().length());
        verify(subscription).cancel();
    }
}
