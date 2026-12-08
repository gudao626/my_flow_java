package com.myflow.github;

import static org.mockito.Mockito.*;

import com.myflow.common.Jsons;
import com.myflow.exception.BusinessException;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class CiJobDiscoveryTest {
    private static final String HEAD = "a".repeat(40);
    private static final String BASE = "b".repeat(40);
    private static final String PR = "https://github.com/o/r/pull/1";
    private final GitHubClient github = mock(GitHubClient.class);
    private final CiJobDiscovery discovery = new CiJobDiscovery(github);

    private GitHubClient.Result pr(String head) {
        var body = Jsons.obj();
        body.set("head", Jsons.obj().put("sha", head));
        body.set("base", Jsons.obj().put("sha", BASE));
        return new GitHubClient.Result(body, false);
    }

    private GitHubClient.Result runs(int count, boolean next) {
        var body = Jsons.obj().put("total_count", count);
        body.putArray("workflow_runs").add(Jsons.obj().put("id", 123).put("head_sha", HEAD));
        return new GitHubClient.Result(body, next);
    }

    private GitHubClient.Result jobs() {
        var body = Jsons.obj().put("total_count", 2);
        body.putArray("jobs")
                .add(
                        Jsons.obj()
                                .put("id", 456)
                                .put("run_id", 123)
                                .put("head_sha", HEAD)
                                .put("name", "build")
                                .put("status", "completed")
                                .put("conclusion", "failure"))
                .add(
                        Jsons.obj()
                                .put("id", 457)
                                .put("run_id", 123)
                                .put("head_sha", "c".repeat(40))
                                .put("name", "other commit"));
        return new GitHubClient.Result(body, false);
    }

    @Test
    void discoversOnlySameShaJobsAndBuildsCanonicalUrl() {
        when(github.get("/repos/o/r/pulls/1")).thenReturn(pr(HEAD), pr(HEAD));
        when(github.get("/repos/o/r/actions/runs?head_sha=" + HEAD + "&per_page=3"))
                .thenReturn(runs(1, false));
        when(github.get("/repos/o/r/actions/runs/123/jobs?filter=latest&per_page=20"))
                .thenReturn(jobs());
        var report = discovery.discover(PR);
        Assertions.assertEquals("incomplete", report.getStatus());
        Assertions.assertEquals(1, report.getJobs().size());
        Assertions.assertEquals(
                "https://github.com/o/r/actions/runs/123/job/456",
                report.getJobs().get(0).getJobUrl());
        verify(github, times(2)).get("/repos/o/r/pulls/1");
    }

    @Test
    void changedPrVersionDropsAllCandidates() {
        when(github.get("/repos/o/r/pulls/1")).thenReturn(pr(HEAD), pr("d".repeat(40)));
        when(github.get("/repos/o/r/actions/runs?head_sha=" + HEAD + "&per_page=3"))
                .thenReturn(runs(1, false));
        when(github.get("/repos/o/r/actions/runs/123/jobs?filter=latest&per_page=20"))
                .thenReturn(jobs());
        var report = discovery.discover(PR);
        Assertions.assertEquals("stale", report.getStatus());
        Assertions.assertTrue(report.getJobs().isEmpty());
    }

    @Test
    void rejectsMalformedGithubListBeforeOfferingJobs() {
        when(github.get("/repos/o/r/pulls/1")).thenReturn(pr(HEAD));
        when(github.get("/repos/o/r/actions/runs?head_sha=" + HEAD + "&per_page=3"))
                .thenReturn(new GitHubClient.Result(Jsons.obj().put("total_count", 2), false));
        Assertions.assertThrows(BusinessException.class, () -> discovery.discover(PR));
        verify(github, times(2)).get(anyString());
    }
}
