package com.myflow;

import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.JsonNode;
import com.myflow.agent.ToolRegistry;
import com.myflow.github.CiEvidenceCollector;
import com.myflow.github.GitHubTools;
import com.myflow.github.IssueEvidenceCollector;
import com.myflow.github.RepoHealthCollector;
import com.myflow.github.RepoCodeCollector;
import com.myflow.service.IActionDraftService;
import com.myflow.service.IKnowledgeService;
import com.myflow.service.IProjectMemoryService;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class ToolRegistryDefinitionTest {
    @Test
    void genericAddBuildsZeroOneAndTwoParameterToolSchemas() {
        var tools =
                new ToolRegistry(
                        mock(GitHubTools.class),
                        mock(CiEvidenceCollector.class),
                        mock(IssueEvidenceCollector.class),
                        mock(IKnowledgeService.class),
                        mock(RepoHealthCollector.class),
                        mock(RepoCodeCollector.class),
                        mock(IActionDraftService.class),
                        mock(IProjectMemoryService.class));
        Assertions.assertEquals(0, params(tools, "get_utc_time").path("required").size());
        Assertions.assertEquals(
                "pr_url", params(tools, "get_github_pr").path("required").get(0).asText());
        JsonNode draft = params(tools, "create_issue_comment_draft");
        Assertions.assertEquals("issue_url", draft.path("required").get(0).asText());
        Assertions.assertEquals("body", draft.path("required").get(1).asText());
        Assertions.assertFalse(draft.path("additionalProperties").asBoolean());
    }

    private JsonNode params(ToolRegistry tools, String name) {
        for (JsonNode tool : tools.definitions()) {
            if (name.equals(tool.path("function").path("name").asText()))
                return tool.path("function").path("parameters");
        }
        throw new AssertionError("Missing tool: " + name);
    }
}
