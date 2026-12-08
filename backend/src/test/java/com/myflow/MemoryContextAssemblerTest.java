package com.myflow;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.myflow.agent.ChatGraph;
import com.myflow.agent.MemoryContextAssembler;
import com.myflow.agent.ToolRegistry;
import com.myflow.common.Jsons;
import com.myflow.exception.BusinessException;
import com.myflow.llm.ChatModel;
import com.myflow.service.IProjectMemoryService;
import com.myflow.vo.ProjectMemoryVO;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MemoryContextAssemblerTest {
    private final IProjectMemoryService service = mock(IProjectMemoryService.class);
    private final MemoryContextAssembler assembler = new MemoryContextAssembler(service);

    @Test
    void onlyOneExplicitRepoTriggersScopedSearch() {
        var result = new ProjectMemoryVO.Search();
        result.setStatus("empty");
        when(service.search(anyString(), anyString(), eq(3))).thenReturn(result);
        var context = assembler.assemble("https://github.com/Owner/Repo/pull/2，部署经验是什么？");
        Assertions.assertEquals("empty", context.status());
        Assertions.assertEquals("https://github.com/owner/repo", context.repoUrl());
        verify(service).search(eq("https://github.com/owner/repo"), contains("部署经验"), eq(3));
        Assertions.assertEquals("no_repo", assembler.assemble("部署经验是什么？").status());
        Assertions.assertEquals(
                "ambiguous_repo",
                assembler
                        .assemble("比较 https://github.com/a/one 和 https://github.com/b/two")
                        .status());
        verifyNoMoreInteractions(service);
    }

    @Test
    void memoryFailureDoesNotStopChatAndOnlyBoundedDataIsInjected() throws Exception {
        var hit = new ProjectMemoryVO();
        hit.setId("memory-1");
        hit.setContent("a".repeat(900));
        hit.setSourceRef("source-1");
        var search = new ProjectMemoryVO.Search();
        search.setStatus("matched");
        search.getHits().add(hit);
        when(service.search(anyString(), anyString(), eq(3))).thenReturn(search);
        ChatModel model = mock(ChatModel.class);
        when(model.complete(any(), any(), anyBoolean()))
                .thenReturn(Jsons.obj().put("content", "回答"));
        ToolRegistry tools = mock(ToolRegistry.class);
        when(tools.definitions()).thenReturn(Jsons.arr());
        var graph = new ChatGraph(model, tools, assembler);
        var state = graph.run("https://github.com/o/r 的部署经验？", Jsons.arr());
        Assertions.assertEquals("matched", state.path("memory_status").asText());
        Assertions.assertEquals("memory-1", state.path("memory_ids").get(0).asText());
        ArgumentCaptor<ArrayNode> messages = ArgumentCaptor.forClass(ArrayNode.class);
        verify(model).complete(messages.capture(), any(), anyBoolean());
        String prompt = messages.getValue().toString();
        Assertions.assertTrue(prompt.contains("memory-1"));
        Assertions.assertFalse(prompt.contains("a".repeat(601)));
        boolean lowerPriorityMemory = false;
        for (var item : messages.getValue()) {
            if (item.path("content").asText("").contains("memory-1")) {
                lowerPriorityMemory = "user".equals(item.path("role").asText());
            }
        }
        Assertions.assertTrue(lowerPriorityMemory);
        Assertions.assertEquals(
                "https://github.com/o/r 的部署经验？",
                messages.getValue().get(messages.getValue().size() - 1).path("content").asText());

        reset(service);
        when(service.search(anyString(), anyString(), eq(3)))
                .thenThrow(new BusinessException(503, "db offline"));
        var degraded = graph.run("https://github.com/o/r 的部署经验？", Jsons.arr());
        Assertions.assertEquals("unavailable", degraded.path("memory_status").asText());
        Assertions.assertEquals("回答", degraded.path("reply").asText());
    }
}
