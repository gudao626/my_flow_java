package com.myflow.service.impl;

import com.myflow.agent.CollaborationGraph;
import com.myflow.common.Jsons;
import com.myflow.dto.WorkflowRequestDTO;
import com.myflow.entity.WorkflowRecord;
import com.myflow.exception.BusinessException;
import com.myflow.github.CiJobDiscovery;
import com.myflow.mapper.WorkflowRecordMapper;
import com.myflow.service.IWorkflowService;
import com.myflow.utils.PageUtils;
import com.myflow.vo.*;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class WorkflowServiceImpl implements IWorkflowService {
    private final CollaborationGraph graph;
    private final CiJobDiscovery jobDiscovery;
    private final WorkflowRecordMapper records;

    @Override
    public CiJobDiscoveryVO discoverJobs(String prUrl) {
        return jobDiscovery.discover(prUrl);
    }

    @Override
    public WorkflowReportVO run(WorkflowRequestDTO request) {
        // 图执行不包在数据库长事务中；模型分析完成后仅保存一次结果。
        var report = graph.run(request);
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
}
