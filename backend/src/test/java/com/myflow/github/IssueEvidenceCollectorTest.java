package com.myflow.github;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.myflow.common.Jsons;
import com.myflow.config.FlowConfig;
import com.myflow.exception.BusinessException;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class IssueEvidenceCollectorTest {
    private final GitHubClient github = mock(GitHubClient.class);
    private final IssueEvidenceCollector collector =
            new IssueEvidenceCollector(
                    github,
                    new FlowConfig("", "private-api-key", "", "private-github-token", "unused"));
    private static final String URL = "https://github.com/o/r/issues/12";

    private ObjectNode metadata() {
        ObjectNode data =
                Jsons.obj()
                        .put("number", 12)
                        .put("state", "open")
                        .put("title", "Checkout fails with HTTP 500")
                        .put("body", "Steps to reproduce checkout failure")
                        .put("updated_at", "2026-11-26T01:00:00Z");
        data.putArray("labels").add(Jsons.obj().put("name", "bug"));
        data.putArray("assignees").add(Jsons.obj().put("login", "existing-owner"));
        return data;
    }

    @Test
    void parsesAndCanonicalizesOnlyGithubIssueUrls() {
        Assertions.assertEquals(
                URL, IssueEvidenceCollector.parse(" " + URL + "/?x=1#issuecomment-1 ").url());
        for (String url :
                new String[] {
                    "https://evil.test/o/r/issues/12",
                    "https://github.com.evil.test/o/r/issues/12",
                    "https://user@github.com/o/r/issues/12",
                    "http://github.com/o/r/issues/12",
                    "https://github.com/o/r/pull/12",
                    "https://github.com/o/../issues/12"
                }) {
            Assertions.assertThrows(
                    BusinessException.class, () -> IssueEvidenceCollector.parse(url));
        }
        verifyNoInteractions(github);
    }

    @Test
    void boundedSanitizedEvidenceKeepsActualMetadata() {
        ObjectNode data =
                metadata().put("body", "private-api-key private-github-token " + "x".repeat(9000));
        when(github.get("/repos/o/r/issues/12")).thenReturn(new GitHubClient.Result(data, false));
        var evidence = collector.collect(URL);
        Assertions.assertEquals("available", evidence.getStatus());
        Assertions.assertEquals("existing-owner", evidence.getAssignees().get(0));
        Assertions.assertEquals("bug", evidence.getLabels().get(0));
        Assertions.assertTrue(evidence.isBodyTruncated());
        String body = evidence.getSources().get(1).getText();
        Assertions.assertTrue(body.length() <= IssueEvidenceCollector.MAX_BODY_CHARS);
        Assertions.assertFalse(body.contains("private-api-key"));
        Assertions.assertFalse(body.contains("private-github-token"));
        Assertions.assertTrue(body.contains("[REDACTED]"));
    }

    @Test
    void refusesPullRequestsEvenWhenUsingIssuesApi() {
        ObjectNode data = metadata();
        data.set("pull_request", Jsons.obj());
        when(github.get(anyString())).thenReturn(new GitHubClient.Result(data, false));
        BusinessException error =
                Assertions.assertThrows(BusinessException.class, () -> collector.collect(URL));
        Assertions.assertEquals(422, error.getStatus());
    }

    @Test
    void rejectsMismatchedMetadata() {
        when(github.get(anyString()))
                .thenReturn(new GitHubClient.Result(metadata().put("number", 13), false));
        Assertions.assertThrows(BusinessException.class, () -> collector.collect(URL));
    }

    @Test
    void unavailableSourceRemainsUnavailableWithCanonicalUrl() {
        when(github.get(anyString())).thenThrow(new BusinessException(403, "denied"));
        var evidence = collector.collect(URL);
        Assertions.assertEquals("unavailable", evidence.getStatus());
        Assertions.assertEquals(URL, evidence.getSourceUrl());
        Assertions.assertTrue(evidence.getSources().isEmpty());
        Assertions.assertTrue(
                evidence.getLimitations().stream().anyMatch(item -> item.contains("403")));
    }
}
