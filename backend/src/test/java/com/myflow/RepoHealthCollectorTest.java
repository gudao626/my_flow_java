package com.myflow;

import static org.mockito.Mockito.*;

import com.myflow.common.Jsons;
import com.myflow.exception.BusinessException;
import com.myflow.github.GitHubClient;
import com.myflow.github.RepoHealthCollector;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class RepoHealthCollectorTest {
    private final GitHubClient github = mock(GitHubClient.class);
    private final RepoHealthCollector collector = new RepoHealthCollector(github);
    private final String base = "/repos/o/r";

    @Test
    void filtersPullRequestsFromIssuesAndMarksBoundedPages() {
        when(github.get(base))
                .thenReturn(
                        new GitHubClient.Result(
                                Jsons.obj().put("full_name", "o/r").put("default_branch", "main"),
                                false));
        var issues = Jsons.arr();
        issues.add(Jsons.obj().put("number", 1).put("title", "bug"));
        issues.add(
                Jsons.obj().put("number", 2).put("title", "PR").set("pull_request", Jsons.obj()));
        when(github.get(base + "/issues?state=open&per_page=20"))
                .thenReturn(new GitHubClient.Result(issues, true));
        var prs = Jsons.arr().add(Jsons.obj().put("number", 2).put("title", "change"));
        when(github.get(base + "/pulls?state=open&per_page=20"))
                .thenReturn(new GitHubClient.Result(prs, false));
        var runs = Jsons.obj().put("total_count", 12);
        runs.set(
                "workflow_runs",
                Jsons.arr()
                        .add(
                                Jsons.obj()
                                        .put("id", 3)
                                        .put("name", "CI")
                                        .put("status", "completed")
                                        .put("conclusion", "failure")));
        when(github.get(base + "/actions/runs?branch=main&per_page=10"))
                .thenReturn(new GitHubClient.Result(runs, false));

        var report = collector.collect("https://github.com/o/r");
        Assertions.assertEquals("available", report.getStatus());
        Assertions.assertEquals(1, report.getIssueSampleCount());
        Assertions.assertEquals(1, report.getPrSampleCount());
        Assertions.assertEquals(1, report.getRunSampleCount());
        Assertions.assertTrue(report.isIssuesHasMore());
        Assertions.assertTrue(report.isRunsHasMore());
        Assertions.assertEquals(
                "https://github.com/o/r/issues/1", report.getIssues().get(0).getUrl());
    }

    @Test
    void oneSourceFailureRetainsOtherEvidenceWithoutCallingModel() {
        when(github.get(base))
                .thenReturn(
                        new GitHubClient.Result(
                                Jsons.obj().put("full_name", "o/r").put("default_branch", "main"),
                                false));
        when(github.get(base + "/issues?state=open&per_page=20"))
                .thenThrow(new BusinessException(403, "private upstream response"));
        when(github.get(base + "/pulls?state=open&per_page=20"))
                .thenReturn(
                        new GitHubClient.Result(
                                Jsons.arr().add(Jsons.obj().put("number", 5)), false));
        var runs = Jsons.obj().put("total_count", 0);
        runs.set("workflow_runs", Jsons.arr());
        when(github.get(base + "/actions/runs?branch=main&per_page=10"))
                .thenReturn(new GitHubClient.Result(runs, false));

        var report = collector.collect("https://github.com/o/r");
        Assertions.assertEquals("partial", report.getStatus());
        Assertions.assertEquals(1, report.getPrSampleCount());
        Assertions.assertFalse(Jsons.write(report).contains("private upstream response"));
        Assertions.assertThrows(
                BusinessException.class,
                () -> collector.collect("https://github.com/o/r/../../evil"));
    }
}
