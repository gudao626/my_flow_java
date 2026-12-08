package com.myflow;

import static org.mockito.Mockito.*;

import com.myflow.common.Jsons;
import com.myflow.config.FlowConfig;
import com.myflow.exception.BusinessException;
import com.myflow.github.GitHubClient;
import com.myflow.github.RepoCodeCollector;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

class RepoCodeCollectorTest {
    private static final String SHA = "a".repeat(40);
    private final GitHubClient github = mock(GitHubClient.class);
    private final RepoCodeCollector code = new RepoCodeCollector(github, new FlowConfig("", "", "", ""));

    @Test
    void listsAtResolvedCommitAndReadsLineNumberedFileAtSameCommit() {
        when(github.get("/repos/demo/repo"))
                .thenReturn(new GitHubClient.Result(
                        Jsons.obj().put("full_name", "demo/repo").put("default_branch", "main"), false));
        when(github.get("/repos/demo/repo/commits/main"))
                .thenReturn(new GitHubClient.Result(Jsons.obj().put("sha", SHA), false));
        var children = Jsons.arr();
        children.add(Jsons.obj().put("path", "src").put("type", "dir"));
        children.add(Jsons.obj().put("path", "README.md").put("type", "file").put("size", 12));
        when(github.get("/repos/demo/repo/contents?ref=" + SHA))
                .thenReturn(new GitHubClient.Result(children, false));
        var listed = code.list("https://github.com/Demo/Repo", "", "");
        Assertions.assertEquals(SHA, listed.getCommitSha());
        Assertions.assertEquals(2, listed.getEntries().size());

        String source = "first\nsecond\nthird\n";
        when(github.get("/repos/demo/repo/contents/src/App.java?ref=" + SHA))
                .thenReturn(new GitHubClient.Result(
                        Jsons.obj().put("type", "file").put("path", "src/App.java")
                                .put("encoding", "base64")
                                .put("size", source.getBytes(StandardCharsets.UTF_8).length)
                                .put("content", Base64.getEncoder().encodeToString(source.getBytes(StandardCharsets.UTF_8))),
                        false));
        var file = code.read("https://github.com/demo/repo", "src/App.java", SHA, 2);
        Assertions.assertEquals(2, file.getLines().get(0).getNumber());
        Assertions.assertEquals(3, file.getTotalLines());
        Assertions.assertEquals("second", file.getLines().get(0).getText());
        Assertions.assertEquals("https://github.com/demo/repo/blob/" + SHA + "/src/App.java#L2-L3",
                file.getSourceUrl());
        verify(github, times(1)).get("/repos/demo/repo/commits/main");
    }

    @Test
    void rejectsTraversalAndUnpinnedReadBeforeGitHubRequest() {
        Assertions.assertThrows(BusinessException.class,
                () -> code.list("https://github.com/demo/repo", "../.env", SHA));
        Assertions.assertThrows(BusinessException.class,
                () -> code.read("https://github.com/demo/repo", "README.md", "", 1));
        verifyNoInteractions(github);
    }

    @Test
    void rejectsOversizedFileWithoutReturningCode() {
        when(github.get("/repos/demo/repo/contents/large.txt?ref=" + SHA))
                .thenReturn(new GitHubClient.Result(
                        Jsons.obj().put("type", "file").put("path", "large.txt")
                                .put("encoding", "base64").put("size", 65_537), false));
        Assertions.assertThrows(BusinessException.class,
                () -> code.read("https://github.com/demo/repo", "large.txt", SHA, 1));
    }

    @Test
    void returnsNextLineWhenFileExceedsOneContextPage() {
        String source = "entry\n".repeat(61);
        when(github.get("/repos/demo/repo/contents/notes.txt?ref=" + SHA))
                .thenReturn(new GitHubClient.Result(
                        Jsons.obj().put("type", "file").put("path", "notes.txt")
                                .put("encoding", "base64")
                                .put("size", source.getBytes(StandardCharsets.UTF_8).length)
                                .put("content", Base64.getEncoder().encodeToString(source.getBytes(StandardCharsets.UTF_8))),
                        false));
        var first = code.read("https://github.com/demo/repo", "notes.txt", SHA, 1);
        Assertions.assertEquals(60, first.getLines().size());
        Assertions.assertEquals(61, first.getNextLine());
        Assertions.assertTrue(first.isTruncated());
        var second = code.read("https://github.com/demo/repo", "notes.txt", SHA, first.getNextLine());
        Assertions.assertEquals(1, second.getLines().size());
        Assertions.assertEquals(0, second.getNextLine());
    }
}
