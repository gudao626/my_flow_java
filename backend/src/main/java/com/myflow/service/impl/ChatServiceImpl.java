package com.myflow.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.myflow.agent.ChatGraph;
import com.myflow.agent.SessionStore;
import com.myflow.common.Jsons;
import com.myflow.dto.ChatRequestDTO;
import com.myflow.exception.BusinessException;
import com.myflow.service.IChatService;
import com.myflow.service.IExecutionService;
import com.myflow.vo.ChatResponseVO;
import com.myflow.vo.ExecutionVO;
import com.myflow.vo.SessionVO;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements IChatService {
    private final ChatGraph chatGraph;
    private final SessionStore sessionStore;
    private final IExecutionService executionService;

    @Override
    public SessionVO createSession() {
        SessionVO result = new SessionVO();
        result.setSessionId(sessionStore.create());
        return result;
    }

    @Override
    public ChatResponseVO chat(ChatRequestDTO request) {
        long started = System.nanoTime();
        UUID traceId = UUID.randomUUID();
        String message = request.getMessage().strip();

        ObjectNode state = runAgent(message, request.getSessionId());
        ExecutionVO execution = buildExecution(state, traceId, started);

        ChatResponseVO result = new ChatResponseVO();
        result.setReply(state.path("reply").asText());
        result.setExecution(execution);
        try {
            executionService.saveExecution(execution);
            result.setExecutionSaved(true);
        } catch (DataAccessException | BusinessException exception) {
            // 辅助记录失败时保留已生成回答，不能自动重新调用模型。
            log.warn("Execution save failed traceId={}", traceId);
            result.getWarnings().add("回答已生成，但执行记录保存失败；请保留本次响应。");
        }
        return result;
    }

    private ObjectNode runAgent(String message, UUID sessionId) {
        if (sessionId == null) {
            return chatGraph.run(message, Jsons.arr());
        }
        SessionStore.Session session = sessionStore.get(sessionId);
        synchronized (session) {
            ObjectNode state = chatGraph.run(message, session.history.deepCopy());
            session.history.add(Jsons.obj().put("role", "user").put("content", message));
            session.history.add(
                    Jsons.obj()
                            .put("role", "assistant")
                            .put("content", state.path("reply").asText()));
            while (session.history.size() > 10) {
                session.history.remove(0);
            }
            return state;
        }
    }

    private ExecutionVO buildExecution(ObjectNode state, UUID traceId, long started) {
        ExecutionVO execution = new ExecutionVO();
        execution.setTraceId(traceId);
        execution.setDurationMs(ChatGraph.elapsed(started));
        execution.setModelCalls(state.path("model_calls").asInt());
        execution.setToolRounds(state.path("tool_rounds").asInt());
        execution.setToolCallsUsed(state.path("tool_calls_used").asInt());
        execution.setFinishReason(state.path("finish_reason").asText());
        execution.setMemoryStatus(state.path("memory_status").asText("no_repo"));
        execution.setMemoryRepoUrl(state.path("memory_repo_url").asText(null));
        for (JsonNode id : state.path("memory_ids")) execution.getMemoryIds().add(id.asText());
        execution.setHistoryMessagesDropped(state.path("history_messages_dropped").asInt());
        execution.setToolResultsTruncated(state.path("tool_results_truncated").asInt());
        execution.setModelMessageChars(state.path("model_message_chars").asInt());
        execution.setContextBudgetMode("character_estimate");

        for (JsonNode event : state.path("tool_events")) {
            execution
                    .getTools()
                    .add(Jsons.MAPPER.convertValue(event, ExecutionVO.ToolExecution.class));
            if (!event.path("cached").asBoolean()
                    && !"budget_exhausted".equals(event.path("status").asText())) {
                execution.setToolsExecuted(execution.getToolsExecuted() + 1);
            }
        }
        return execution;
    }
}
