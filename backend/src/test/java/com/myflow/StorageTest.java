package com.myflow;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.myflow.agent.ChatGraph;
import com.myflow.agent.SessionStore;
import com.myflow.common.Jsons;
import com.myflow.dto.ChatRequestDTO;
import com.myflow.service.IExecutionService;
import com.myflow.service.impl.ChatServiceImpl;
import com.myflow.vo.ChatResponseVO;
import com.myflow.vo.ExecutionVO;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.UUID;

import javax.sql.DataSource;

@SpringBootTest
class StorageTest {
    @Autowired DataSource dataSource;
    @Autowired IExecutionService executionService;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String path = "target/test-data/refactor-" + UUID.randomUUID() + ".sqlite3";
        registry.add("myflow.database", () -> path);
    }

    @Test
    void existingJsonPayloadIsStillReadableThroughMybatis() throws Exception {
        UUID id = UUID.randomUUID();
        // 模拟重构前已落库的行，不通过新的 Service 写入。
        String payload =
                Jsons.obj()
                        .put("trace_id", id.toString())
                        .put("finish_reason", "completed")
                        .put("model_calls", 1)
                        .put("duration_ms", 20)
                        .put("tool_rounds", 0)
                        .put("tool_calls_used", 0)
                        .put("tools_executed", 0)
                        .set(
                                "tools",
                                Jsons.arr()
                                        .add(
                                                Jsons.obj()
                                                        .put("round", 1)
                                                        .put("tool_name", "get_utc_time")
                                                        .put("status", "success")
                                                        .put("cached", false)
                                                        .put("duration_ms", 2.5)))
                        .toString();
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement =
                        connection.prepareStatement(
                                "INSERT INTO executions(id,finish_reason,payload) VALUES(?,?,?)")) {
            statement.setString(1, id.toString());
            statement.setString(2, "completed");
            statement.setString(3, payload);
            statement.executeUpdate();
        }
        ExecutionVO result = executionService.getExecution(id);
        Assertions.assertEquals(id, result.getTraceId());
        Assertions.assertEquals(1, result.getModelCalls());
        // 历史 JSON 的非空工具列表在子类合并后仍能读取，字段命名保持 snake_case。
        Assertions.assertEquals("get_utc_time", result.getTools().get(0).getToolName());
        Assertions.assertEquals(2.5, result.getTools().get(0).getDurationMs());
        Assertions.assertEquals(
                Jsons.parse(payload).path("tools"), Jsons.parse(Jsons.write(result)).path("tools"));
        Assertions.assertTrue(
                executionService.queryPage(50, 0, "completed").getItems().stream()
                        .anyMatch(item -> id.equals(item.getTraceId())));
        Assertions.assertEquals(
                0, executionService.queryPage(50, 0, "tool_budget_exhausted").getTotal());
    }

    @Test
    void storageFailurePreservesTypedReplyAndDoesNotRepeatAgent() {
        ChatGraph graph = mock(ChatGraph.class);
        IExecutionService store = mock(IExecutionService.class);
        ObjectNode state =
                Jsons.obj()
                        .put("reply", "回答成功")
                        .put("model_calls", 1)
                        .put("tool_rounds", 0)
                        .put("tool_calls_used", 0)
                        .put("finish_reason", "completed");
        state.set("tool_events", Jsons.arr());
        when(graph.run(anyString(), any())).thenReturn(state);
        doThrow(new DataAccessResourceFailureException("storage down"))
                .when(store)
                .saveExecution(any());

        ChatRequestDTO request = new ChatRequestDTO();
        request.setMessage("你好");
        ChatResponseVO response =
                new ChatServiceImpl(graph, new SessionStore(), store).chat(request);
        Assertions.assertEquals("回答成功", response.getReply());
        Assertions.assertFalse(response.isExecutionSaved());
        Assertions.assertFalse(response.getWarnings().isEmpty());
        verify(graph, times(1)).run(anyString(), any());
    }
}
