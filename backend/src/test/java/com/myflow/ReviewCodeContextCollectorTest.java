package com.myflow;

import static org.mockito.Mockito.*;

import com.myflow.common.Jsons;
import com.myflow.exception.BusinessException;
import com.myflow.github.RepoCodeCollector;
import com.myflow.review.ReviewCodeContextCollector;
import com.myflow.vo.RepoCodeVO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ReviewCodeContextCollectorTest {
    private static final String SHA = "a".repeat(40);
    private final RepoCodeCollector code = mock(RepoCodeCollector.class);
    private final ReviewCodeContextCollector collector = new ReviewCodeContextCollector(code);

    private com.fasterxml.jackson.databind.node.ObjectNode context(String patch) {
        var context = Jsons.obj().put("source_url", "https://github.com/demo/repo/pull/3")
                .put("head_sha", SHA);
        var files = Jsons.obj();
        files.putArray("items").add(Jsons.obj().put("filename", "src/App.java")
                .put("status", "modified").put("patch_status", "provided").put("patch", patch));
        context.set("files", files);
        return context;
    }

    @Test
    void readsHeadCommitNearPatchHunkAndKeepsOnlyBoundedLines() {
        var source = new RepoCodeVO();
        source.setSourceUrl("https://github.com/demo/repo/blob/" + SHA + "/src/App.java#L12-L71");
        source.setStartLine(12);
        for (int i = 12; i < 50; i++) {
            var line = new RepoCodeVO.Line();
            line.setNumber(i);
            line.setText("x".repeat(300));
            source.getLines().add(line);
        }
        when(code.read("https://github.com/demo/repo", "src/App.java", SHA, 12)).thenReturn(source);
        var context = context("@@ -20,3 +20,4 @@ public class App\n+changed");
        collector.enrich(context);
        var extra = context.path("code_context");
        Assertions.assertEquals("available", extra.path("status").asText());
        Assertions.assertEquals(24, extra.path("items").get(0).path("lines").size());
        Assertions.assertEquals(160, extra.path("items").get(0).path("lines").get(0).path("text").asText().length());
        Assertions.assertTrue(extra.path("items").get(0).path("source_url").asText().endsWith("#L12-L35"));
    }

    @Test
    void missingCodeDoesNotDiscardPatch() {
        when(code.read(anyString(), anyString(), anyString(), anyInt()))
                .thenThrow(new BusinessException(404, "GitHub file unavailable"));
        var context = context("@@ -1 +1 @@\n-old\n+new");
        collector.enrich(context);
        Assertions.assertEquals("unavailable", context.path("code_context").path("status").asText());
        Assertions.assertEquals("@@ -1 +1 @@\n-old\n+new",
                context.path("files").path("items").get(0).path("patch").asText());
    }

    @Test
    void patchWithoutHunkDoesNotCallGitHub() {
        var context = context("+line");
        collector.enrich(context);
        Assertions.assertEquals("not_attempted", context.path("code_context").path("status").asText());
        verifyNoInteractions(code);
    }
}
