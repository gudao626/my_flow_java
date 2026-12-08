package com.myflow.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.myflow.common.Jsons;
import com.myflow.entity.*;
import com.myflow.exception.BusinessException;
import com.myflow.mapper.*;
import com.myflow.vo.AgentRunVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Agent 运行轨迹中心：持久化 AgentRun/WorkflowRun/TaskRun，并把同一事件发布给 SSE。
 * 轨迹属于可观测辅助链路，写入失败只记录日志，不阻断主 Agent 结果。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TraceService {
    private final AgentRunRecordMapper agents;
    private final WorkflowRunTraceMapper workflows;
    private final TaskRunRecordMapper tasks;
    private final RunEventRecordMapper events;
    private final Map<String, CopyOnWriteArrayList<SseEmitter>> subscribers = new ConcurrentHashMap<>();

    public UUID startAgentRun(String agentType, UUID sessionId, String inputSummary) {
        UUID id = UUID.randomUUID();
        var record = new AgentRunRecord();
        record.setId(id.toString());
        record.setAgentType(agentType);
        record.setSessionId(sessionId == null ? null : sessionId.toString());
        record.setStatus("running");
        record.setInputSummary(limit(inputSummary, 1000));
        record.setStartedAt(Instant.now().toString());
        safe(() -> agents.insert(record), "start agent");
        publish(id, null, null, "agent_started", "running", agentType + " 已启动", null);
        return id;
    }

    public UUID startWorkflowRun(UUID agentRunId, String workflowType, String sourceUrl) {
        UUID id = UUID.randomUUID();
        var record = new WorkflowRunTraceRecord();
        record.setId(id.toString());
        record.setAgentRunId(agentRunId.toString());
        record.setWorkflowType(workflowType);
        record.setSourceUrl(limit(sourceUrl, 1000));
        record.setStatus("running");
        record.setStartedAt(Instant.now().toString());
        safe(() -> workflows.insert(record), "start workflow");
        publish(agentRunId, id, null, "workflow_started", "running", workflowType + " 工作流已启动", null);
        return id;
    }

    public UUID startTask(UUID agentRunId, UUID workflowRunId, String taskType, String taskName,
                          int sequenceNo, String inputSummary) {
        UUID id = UUID.randomUUID();
        var record = new TaskRunRecord();
        record.setId(id.toString());
        record.setAgentRunId(agentRunId == null ? null : agentRunId.toString());
        record.setWorkflowRunId(workflowRunId == null ? null : workflowRunId.toString());
        record.setTaskType(taskType);
        record.setTaskName(taskName);
        record.setSequenceNo(sequenceNo);
        record.setStatus("running");
        record.setStartedAt(Instant.now().toString());
        record.setInputSummary(limit(inputSummary, 1000));
        safe(() -> tasks.insert(record), "start task");
        if (agentRunId != null)
            publish(agentRunId, workflowRunId, id, "task_started", "running", taskName + " 已启动", null);
        return id;
    }

    public void completeTask(UUID agentRunId, UUID taskId, String status, String outputSummary, String errorKind) {
        if (taskId == null) return;
        TaskRunRecord record;
        try { record = tasks.selectById(taskId.toString()); }
        catch (RuntimeException exception) { log.warn("Trace complete task lookup failed"); return; }
        long duration = 0;
        UUID workflowId = null;
        String taskName = "task";
        if (record != null) {
            taskName = record.getTaskName();
            if (record.getWorkflowRunId() != null) workflowId = UUID.fromString(record.getWorkflowRunId());
            duration = elapsed(record.getStartedAt());
            record.setStatus(status);
            record.setFinishedAt(Instant.now().toString());
            record.setDurationMs(duration);
            record.setOutputSummary(limit(outputSummary, 1000));
            record.setErrorKind(limit(errorKind, 100));
            safe(() -> tasks.updateById(record), "complete task");
        }
        if (agentRunId != null)
            publish(agentRunId, workflowId, taskId, "task_completed", status,
                    taskName + " " + status, Map.of("duration_ms", duration, "error_kind", Objects.toString(errorKind, "")));
    }

    public void completeWorkflow(UUID agentRunId, UUID workflowId, String status) {
        if (workflowId == null) return;
        WorkflowRunTraceRecord record;
        try { record = workflows.selectById(workflowId.toString()); }
        catch (RuntimeException exception) { log.warn("Trace complete workflow lookup failed"); return; }
        if (record != null) {
            record.setStatus(status);
            record.setFinishedAt(Instant.now().toString());
            record.setDurationMs(elapsed(record.getStartedAt()));
            safe(() -> workflows.updateById(record), "complete workflow");
        }
        if (agentRunId != null) publish(agentRunId, workflowId, null, "workflow_completed", status, "工作流 " + status, null);
    }

    public void completeAgent(UUID agentRunId, String status, String outputSummary, String errorKind) {
        if (agentRunId == null) return;
        AgentRunRecord record;
        try { record = agents.selectById(agentRunId.toString()); }
        catch (RuntimeException exception) { log.warn("Trace complete agent lookup failed"); return; }
        if (record != null) {
            record.setStatus(status);
            record.setFinishedAt(Instant.now().toString());
            record.setDurationMs(elapsed(record.getStartedAt()));
            record.setOutputSummary(limit(outputSummary, 1000));
            record.setErrorKind(limit(errorKind, 100));
            safe(() -> agents.updateById(record), "complete agent");
        }
        publish(agentRunId, null, null, "agent_completed", status, "AgentRun " + status, null);
    }

    public AgentRunVO detail(UUID id) {
        var agent = agents.selectById(id.toString());
        if (agent == null) throw new BusinessException(404, "Agent 运行记录不存在。");
        var result = new AgentRunVO();
        result.setAgentRunId(agent.getId());
        result.setAgentType(agent.getAgentType());
        result.setSessionId(agent.getSessionId());
        result.setStatus(agent.getStatus());
        result.setInputSummary(agent.getInputSummary());
        result.setOutputSummary(agent.getOutputSummary());
        result.setStartedAt(agent.getStartedAt());
        result.setFinishedAt(agent.getFinishedAt());
        result.setDurationMs(agent.getDurationMs());
        result.setErrorKind(agent.getErrorKind());
        var workflow = workflows.selectOne(Wrappers.<WorkflowRunTraceRecord>lambdaQuery()
                .eq(WorkflowRunTraceRecord::getAgentRunId, id.toString()).last("LIMIT 1"));
        if (workflow != null) {
            var view = new AgentRunVO.WorkflowTrace();
            view.setWorkflowRunId(workflow.getId());
            view.setWorkflowType(workflow.getWorkflowType());
            view.setSourceUrl(workflow.getSourceUrl());
            view.setStatus(workflow.getStatus());
            view.setStartedAt(workflow.getStartedAt());
            view.setFinishedAt(workflow.getFinishedAt());
            view.setDurationMs(workflow.getDurationMs());
            result.setWorkflow(view);
        }
        tasks.selectList(Wrappers.<TaskRunRecord>lambdaQuery().eq(TaskRunRecord::getAgentRunId, id.toString())
                .orderByAsc(TaskRunRecord::getSequenceNo)).forEach(row -> {
                    var task = new AgentRunVO.TaskTrace();
                    task.setTaskRunId(row.getId()); task.setWorkflowRunId(row.getWorkflowRunId());
                    task.setTaskType(row.getTaskType()); task.setTaskName(row.getTaskName());
                    task.setSequenceNo(row.getSequenceNo()); task.setStatus(row.getStatus());
                    task.setStartedAt(row.getStartedAt()); task.setFinishedAt(row.getFinishedAt());
                    task.setDurationMs(row.getDurationMs()); task.setInputSummary(row.getInputSummary());
                    task.setOutputSummary(row.getOutputSummary()); task.setErrorKind(row.getErrorKind());
                    result.getTasks().add(task);
                });
        events.selectAfter(id.toString(), 0).forEach(row -> result.getEvents().add(eventView(row)));
        return result;
    }

    public SseEmitter subscribe(UUID agentRunId, long afterSeq) {
        if (agents.selectById(agentRunId.toString()) == null)
            throw new BusinessException(404, "Agent 运行记录不存在。");
        var emitter = new SseEmitter(0L);
        String key = agentRunId.toString();
        subscribers.computeIfAbsent(key, ignored -> new CopyOnWriteArrayList<>()).add(emitter);
        Runnable remove = () -> removeSubscriber(key, emitter);
        emitter.onCompletion(remove); emitter.onTimeout(remove); emitter.onError(ignored -> remove.run());
        events.selectAfter(key, afterSeq).forEach(row -> send(emitter, row));
        var current = agents.selectById(key);
        if (current != null && !"running".equals(current.getStatus())) {
            send(emitter, event("run_state", current.getStatus(), "历史 AgentRun 已结束", null));
            emitter.complete(); remove.run();
        }
        return emitter;
    }

    private void publish(UUID agentId, UUID workflowId, UUID taskId, String eventType,
                         String status, String message, Map<String, Object> extra) {
        if (agentId == null) return;
        var row = new RunEventRecord();
        row.setId(UUID.randomUUID().toString()); row.setAgentRunId(agentId.toString());
        row.setWorkflowRunId(workflowId == null ? null : workflowId.toString());
        row.setTaskRunId(taskId == null ? null : taskId.toString()); row.setEventType(eventType);
        if (taskId != null) {
            try {
                var task = tasks.selectById(taskId.toString());
                row.setTaskName(task == null ? "task" : task.getTaskName());
            } catch (RuntimeException exception) { row.setTaskName("task"); }
        }
        row.setStatus(status);
        row.setMessage(limit(message, 500)); row.setOccurredAt(Instant.now().toString());
        row.setPayload(Jsons.write(extra == null ? Map.of() : extra));
        var insertedRow = row;
        safe(() -> events.insert(insertedRow), "event");
        // MySQL 自增列通常会回填 seq；若驱动/MP 配置没有回填，则重新读取保证 SSE 有可续传游标。
        if (row.getSeq() == null) {
            try {
                var stored = events.selectById(row.getId());
                if (stored != null) row = stored;
            } catch (RuntimeException exception) { log.warn("Trace event cursor lookup failed"); }
        }
        if (row.getSeq() != null) {
            var live = subscribers.getOrDefault(agentId.toString(), new CopyOnWriteArrayList<>());
            for (var emitter : live) {
                send(emitter, row);
                // 终态事件发送成功后主动结束连接，避免每次完成运行都留下一个 emitter。
                if ("agent_completed".equals(eventType)) {
                    emitter.complete();
                    removeSubscriber(agentId.toString(), emitter);
                }
            }
        }
    }

    private void send(SseEmitter emitter, RunEventRecord row) {
        try { emitter.send(SseEmitter.event().id(Objects.toString(row.getSeq(), "0"))
                .name(row.getEventType()).data(eventView(row))); }
        catch (IOException exception) { emitter.completeWithError(exception); }
    }

    /** 运行已结束时发送一个只存在于本次连接中的提示事件，不写回事件表。 */
    private void send(SseEmitter emitter, AgentRunVO.EventTrace event) {
        try { emitter.send(SseEmitter.event().id(Objects.toString(event.getSeq(), "0"))
                .name(event.getEventType()).data(event)); }
        catch (IOException exception) { emitter.completeWithError(exception); }
    }

    private AgentRunVO.EventTrace eventView(RunEventRecord row) {
        var view = new AgentRunVO.EventTrace(); view.setSeq(row.getSeq()); view.setEventType(row.getEventType());
        view.setTaskName(row.getTaskName()); view.setStatus(row.getStatus()); view.setMessage(row.getMessage());
        view.setOccurredAt(row.getOccurredAt()); return view;
    }

    private AgentRunVO.EventTrace event(String type, String status, String message, Long seq) {
        var view = new AgentRunVO.EventTrace(); view.setSeq(seq); view.setEventType(type); view.setStatus(status); view.setMessage(message); return view;
    }

    private void removeSubscriber(String key, SseEmitter emitter) {
        var list = subscribers.get(key); if (list != null) { list.remove(emitter); if (list.isEmpty()) subscribers.remove(key); }
    }

    private long elapsed(String startedAt) {
        try { return startedAt == null ? 0 : Duration.between(Instant.parse(startedAt), Instant.now()).toMillis(); }
        catch (RuntimeException ignored) { return 0; }
    }

    private String limit(String value, int max) {
        if (value == null) return null; return value.length() <= max ? value : value.substring(0, max) + "…";
    }

    private void safe(Runnable action, String operation) {
        try { action.run(); } catch (RuntimeException exception) {
            log.warn("Trace {} failed; main Agent flow is preserved", operation);
        }
    }
}
