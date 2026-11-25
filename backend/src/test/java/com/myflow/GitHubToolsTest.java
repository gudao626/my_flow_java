package com.myflow;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.myflow.common.*;
import com.myflow.exception.BusinessException;
import com.myflow.github.*;

import org.junit.jupiter.api.*;

class GitHubToolsTest {
    @Test
    void rejectsNonGitHubUrlsAndCredentials() {
        for (String value :
                new String[] {
                    "https://example.com/a/b/pull/1",
                    "https://github.com.evil.test/a/b/pull/1",
                    "https://user@github.com/a/b/pull/1"
                })
            Assertions.assertThrows(BusinessException.class, () -> GitHubTools.parsePr(value));
        Assertions.assertEquals(
                "2", GitHubTools.parsePr("https://github.com/gudao626/my_flow/pull/2").number());
    }

    @Test
    void missingAndLongPatchAreExplicit() {
        ArrayNode rows = Jsons.arr();
        rows.add(Jsons.obj().put("filename", "image.png"));
        rows.add(Jsons.obj().put("filename", "big.java").put("patch", "x".repeat(4001)));
        JsonNode result = GitHubTools.summarizeFiles(rows, true);
        Assertions.assertEquals("incomplete", result.path("status").asText());
        Assertions.assertEquals(
                "unavailable", result.path("items").get(0).path("patch_status").asText());
        Assertions.assertEquals(4000, result.path("items").get(1).path("patch").asText().length());
    }

    @Test
    void partialSuccessIsNotCompleteSuccess() {
        ObjectNode checks = Jsons.obj().put("status", "incomplete");
        checks.putArray("items")
                .add(Jsons.obj().put("status", "completed").put("conclusion", "success"));
        Assertions.assertEquals("insufficient_evidence", GitHubTools.assess(checks));
        ((ObjectNode) checks.path("items").get(0)).put("conclusion", "failure");
        Assertions.assertEquals("failed", GitHubTools.assess(checks));
    }

    @Test
    void changingHeadOrBaseDiscardsEvidence() {
        for (String side : new String[] {"head", "base"}) {
            GitHubClient client = mock(GitHubClient.class);
            ObjectNode before =
                    Jsons.obj().put("title", "Example").put("state", "open").put("merged", false);
            before.set("head", Jsons.obj().put("sha", "a".repeat(40)));
            before.set("base", Jsons.obj().put("sha", "b".repeat(40)));
            ObjectNode after = before.deepCopy();
            ((ObjectNode) after.get(side)).put("sha", "c".repeat(40));
            when(client.get("/repos/o/r/pulls/1"))
                    .thenReturn(
                            new GitHubClient.Result(before, false),
                            new GitHubClient.Result(after, false));
            when(client.get("/repos/o/r/pulls/1/files?per_page=20"))
                    .thenReturn(new GitHubClient.Result(Jsons.arr(), false));
            ObjectNode checkData = Jsons.obj().put("total_count", 0);
            checkData.set("check_runs", Jsons.arr());
            when(client.get(contains("check-runs")))
                    .thenReturn(new GitHubClient.Result(checkData, false));
            ObjectNode result =
                    new GitHubTools(client).reviewContext("https://github.com/o/r/pull/1");
            Assertions.assertEquals("stale", result.path("status").asText());
            Assertions.assertFalse(result.has("files"));
            Assertions.assertFalse(result.has("ci_assessment"));
        }
    }
}
