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
import com.myflow.service.TraceService;
import com.myflow.vo.ChatResponseVO;
import com.myflow.vo.ExecutionVO;
import com.myflow.vo.SessionVO;
import com.myflow.vo.AgentRunStartVO;

import org.springframework.beans.factory.annotation.Autowired;
import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.CompletableFuture;

@Slf4j
@Service
public class ChatServiceImpl implements IChatService {
    private final ChatGraph chatGraph;
    private final SessionStore sessionStore;
    private final IExecutionService executionService;
    private final TraceService traceService;
    private final Executor agentRunExecutor;

    public ChatServiceImpl(ChatGraph chatGraph, SessionStore sessionStore, IExecutionService executionService) {
        this(chatGraph, sessionStore, executionService, null, null);
    }

    public ChatServiceImpl(ChatGraph chatGraph, SessionStore sessionStore, IExecutionService executionService,
                           TraceService traceService) {
        this(chatGraph, sessionStore, executionService, traceService, null);
    }

    @Autowired
    public ChatServiceImpl(ChatGraph chatGraph, SessionStore sessionStore, IExecutionService executionService,
                           TraceService traceService,
                           @org.springframework.beans.factory.annotation.Qualifier("agentRunExecutor") Executor agentRunExecutor) {
        this.chatGraph = chatGraph; this.sessionStore = sessionStore;
        this.executionService = executionService; this.traceService = traceService; this.agentRunExecutor = agentRunExecutor;
    }

    @Override
    public SessionVO createSession() {
        SessionVO result = new SessionVO();
        result.setSessionId(sessionStore.create());
        return result;
    }

    @Override
    public ChatResponseVO chat(ChatRequestDTO request) {
        long started = System.nanoTime();
        UUID traceId = traceService == null ? UUID.randomUUID()
                : traceService.startAgentRun("chat_agent", request.getSessionId(), request.getMessage());
        try {
            var result = execute(request, traceId, started);
            if (traceService != null) traceService.completeAgent(traceId, "completed", result.getReply(), null);
            return result;
        } catch (RuntimeException exception) {
            if (traceService != null) traceService.completeAgent(traceId, "failed", null, exception.getClass().getSimpleName());
            throw exception;
        }
    }

    @Override
    public AgentRunStartVO startAsync(ChatRequestDTO request) {
        if (traceService == null) throw new BusinessException(503, "运行轨迹服务未启用。");
        UUID traceId = traceService.startAgentRun("chat_agent", request.getSessionId(), request.getMessage());
        CompletableFuture.runAsync(() -> {
            try {
                var result = execute(request, traceId, System.nanoTime());
                traceService.completeAgent(traceId, "completed", result.getReply(), null);
            }
            catch (RuntimeException exception) {
                traceService.completeAgent(traceId, "failed", null, exception.getClass().getSimpleName());
            }
        }, agentRunExecutor == null ? Runnable::run : agentRunExecutor);
        return new AgentRunStartVO(traceId.toString(), "running", "/api/agent-runs/" + traceId + "/events");
    }

    private ChatResponseVO execute(ChatRequestDTO request, UUID traceId, long started) {
        String message = request.getMessage().strip();

        ObjectNode state = runAgent(message, request.getSessionId(), traceId);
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

    private ObjectNode runAgent(String message, UUID sessionId, UUID traceId) {
        if (sessionId == null) {
            return traceService == null ? chatGraph.run(message, Jsons.arr()) : chatGraph.run(message, Jsons.arr(), traceId);
        }
        SessionStore.Session session = sessionStore.get(sessionId);
        synchronized (session) {
            ObjectNode state = traceService == null
                    ? chatGraph.run(message, session.history.deepCopy())
                    : chatGraph.run(message, session.history.deepCopy(), traceId);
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
