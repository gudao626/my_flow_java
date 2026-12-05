package com.myflow;

import static org.mockito.Mockito.*;

import com.myflow.agent.ToolRegistry;
import com.myflow.common.Jsons;
import com.myflow.exception.BusinessException;
import com.myflow.github.*;
import com.myflow.service.*;
import com.myflow.vo.RepoCodeVO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class RepoCodeToolScopeTest {
    @Test
    void modelCannotReadAnotherRepositoryThroughServerToken() {
        var code = mock(RepoCodeCollector.class);
        var tools = new ToolRegistry(mock(GitHubTools.class), mock(CiEvidenceCollector.class),
                mock(IssueEvidenceCollector.class), mock(IKnowledgeService.class),
                mock(RepoHealthCollector.class), code, mock(IActionDraftService.class),
                mock(IProjectMemoryService.class));
        var args = Jsons.obj().put("repo_url", "https://github.com/demo/other")
                .put("path", "").put("commit_sha", "");
        var function = Jsons.obj().put("name", "list_repo_code").put("arguments", args.toString());
        var call = Jsons.obj().put("type", "function").set("function", function);
        Assertions.assertThrows(BusinessException.class,
                () -> tools.execute(call, "https://github.com/demo/current"));
        verifyNoInteractions(code);
        when(code.list("https://github.com/demo/other", "", "")).thenReturn(new RepoCodeVO());
        Assertions.assertDoesNotThrow(() -> tools.execute(call, "https://github.com/demo/other"));
    }
}
