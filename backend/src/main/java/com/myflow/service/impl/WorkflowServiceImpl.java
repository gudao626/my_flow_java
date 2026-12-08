package com.myflow.service.impl;

import com.myflow.agent.CollaborationGraph;
import com.myflow.common.Jsons;
import com.myflow.dto.WorkflowRequestDTO;
import com.myflow.entity.WorkflowRecord;
import com.myflow.exception.BusinessException;
import com.myflow.github.CiJobDiscovery;
import com.myflow.mapper.WorkflowRecordMapper;
import com.myflow.service.IWorkflowService;
import com.myflow.service.TraceService;
import com.myflow.utils.PageUtils;
import com.myflow.vo.*;

import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

@Service
@Slf4j
public class WorkflowServiceImpl implements IWorkflowService {
    private final CollaborationGraph graph;
    private final CiJobDiscovery jobDiscovery;
    private final WorkflowRecordMapper records;
    private final TraceService traceService;
    private final Executor agentRunExecutor;

    public WorkflowServiceImpl(CollaborationGraph graph, CiJobDiscovery jobDiscovery, WorkflowRecordMapper records) {
        this(graph, jobDiscovery, records, null, null);
    }

    public WorkflowServiceImpl(CollaborationGraph graph, CiJobDiscovery jobDiscovery, WorkflowRecordMapper records,
                               TraceService traceService) {
        this(graph, jobDiscovery, records, traceService, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public WorkflowServiceImpl(CollaborationGraph graph, CiJobDiscovery jobDiscovery, WorkflowRecordMapper records,
                               TraceService traceService,
                               @org.springframework.beans.factory.annotation.Qualifier("agentRunExecutor") Executor agentRunExecutor) {
        this.graph = graph; this.jobDiscovery = jobDiscovery; this.records = records;
        this.traceService = traceService; this.agentRunExecutor = agentRunExecutor;
    }

    @Override
    public CiJobDiscoveryVO discoverJobs(String prUrl) {
        return jobDiscovery.discover(prUrl);
    }

    @Override
    public WorkflowReportVO run(WorkflowRequestDTO request) {
        UUID agentRunId = traceService == null ? null
                : traceService.startAgentRun("collaboration_agent", null, request.getPrUrl());
        try {
            var report = runWithTrace(request, agentRunId);
            if (traceService != null) traceService.completeAgent(agentRunId, "completed", report.getSummary(), null);
            return report;
        } catch (RuntimeException exception) {
            if (traceService != null) traceService.completeAgent(agentRunId, "failed", null, exception.getClass().getSimpleName());
            throw exception;
        }
    }

    @Override
    public AgentRunStartVO startAsync(WorkflowRequestDTO request) {
        if (traceService == null) throw new BusinessException(503, "运行轨迹服务未启用。");
        UUID agentRunId = traceService.startAgentRun("collaboration_agent", null, request.getPrUrl());
        CompletableFuture.runAsync(() -> {
            try {
                var report = runWithTrace(request, agentRunId, true);
                traceService.completeAgent(agentRunId, "completed", report.getSummary(), null);
            } catch (RuntimeException exception) {
                traceService.completeAgent(agentRunId, "failed", null, exception.getClass().getSimpleName());
            }
        }, agentRunExecutor == null ? Runnable::run : agentRunExecutor);
        return new AgentRunStartVO(agentRunId.toString(), "running", "/api/agent-runs/" + agentRunId + "/events");
    }

    private WorkflowReportVO runWithTrace(WorkflowRequestDTO request, UUID agentRunId) {
        return runWithTrace(request, agentRunId, false);
    }

    private WorkflowReportVO runWithTrace(WorkflowRequestDTO request, UUID agentRunId, boolean parallel) {
        // 图执行不包在数据库长事务中；模型分析完成后仅保存一次结果。
        var report = parallel && traceService != null
                ? graph.runParallel(request, agentRunId)
                : traceService == null ? graph.run(request) : graph.run(request, agentRunId);
        report.setReportSaved(true);
        var record = new WorkflowRecord();
        record.setId(report.getRunId().toString());
        record.setSourceUrl(report.getPrUrl());
        record.setStatus(report.getStatus());
        record.setCreatedAt(report.getCreatedAt());
        record.setPayload(Jsons.write(report));
        try {
            if (records.insert(record) != 1) throw new BusinessException(503, "工作流保存失败。");
        } catch (DataAccessException | BusinessException e) {
            report.setReportSaved(false);
            report.getWarnings().add("工作流已执行，但记录保存失败；请下载 JSON，不要自动重跑。");
            log.warn("Workflow save failed runId={}", report.getRunId());
        }
        return report;
    }

    @Override
    public WorkflowReportVO getRun(UUID id) {
        var row = records.selectById(id.toString());
        if (row == null) throw new BusinessException(404, "工作流记录不存在。");
        return Jsons.MAPPER.convertValue(Jsons.parse(row.getPayload()), WorkflowReportVO.class);
    }

    @Override
    @Transactional(readOnly = true)
    public PageVO<WorkflowReportVO> queryPage(int limit, int offset) {
        PageUtils.check(limit, offset);
        return new PageVO<>(
                records.selectCount(null),
                limit,
                offset,
                records.selectHistory(limit, offset).stream()
                        .map(
                                row ->
                                        Jsons.MAPPER.convertValue(
                                                Jsons.parse(row.getPayload()),
                                                WorkflowReportVO.class))
                        .toList());
    }

    @Override
    @Transactional(readOnly = true)
    public WorkflowMetricsVO metrics() {
        var rows = records.selectHistory(100, 0);
        var result = new WorkflowMetricsVO();
        result.setTotalRuns(records.selectCount(null));
        result.setSampledRuns(rows.size());
        if (!rows.isEmpty()) result.setLatestRunAt(rows.get(0).getCreatedAt());

        double duration = 0;
        double modelCalls = 0;
        long failedStages = 0;
        long observedStages = 0;
        long ready = 0;
        long partial = 0;
        long mismatch = 0;
        long attention = 0;
        long validRows = 0;
        Map<String, Long> statuses = new LinkedHashMap<>();

        for (var row : rows) {
            WorkflowReportVO report;
            try {
                report = Jsons.MAPPER.convertValue(Jsons.parse(row.getPayload()), WorkflowReportVO.class);
            } catch (RuntimeException ex) {
                // 单条历史损坏不应拖垮整个指标面板；保留 sampled_runs，提醒后续人工修复数据。
                statuses.merge("corrupt_snapshot", 1L, Long::sum);
                continue;
            }
            validRows++;
            String status = report.getStatus() == null || report.getStatus().isBlank()
                    ? row.getStatus() : report.getStatus();
            statuses.merge(status, 1L, Long::sum);
            if ("ready_for_human_review".equals(status)) ready++;
            if ("partial".equals(status)) partial++;
            if ("evidence_mismatch".equals(status)) mismatch++;
            if (report.getAttentionItems() != null && !report.getAttentionItems().isEmpty()) attention++;
            duration += report.getDurationMs();
            modelCalls += report.getModelCalls();
            if (report.getSteps() != null) {
                for (var step : report.getSteps()) {
                    if ("skipped".equals(step.getStatus())) continue;
                    observedStages++;
                    if ("failed".equals(step.getStatus())) failedStages++;
                }
            }
        }
        result.setReadyRuns(ready);
        result.setPartialRuns(partial);
        result.setEvidenceMismatchRuns(mismatch);
        result.setAttentionRuns(attention);
        result.setAverageDurationMs(validRows == 0 ? 0 : duration / validRows);
        result.setAverageModelCalls(validRows == 0 ? 0 : modelCalls / validRows);
        result.setStageFailureRate(observedStages == 0 ? 0 : (double) failedStages / observedStages);
        statuses.forEach((status, count) -> result.getStatusBreakdown()
                .add(new WorkflowMetricsVO.StatusCount(status, count)));
        return result;
    }
}
