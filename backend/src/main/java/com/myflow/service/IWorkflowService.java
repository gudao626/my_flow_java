package com.myflow.service;

import com.myflow.dto.WorkflowRequestDTO;
import com.myflow.vo.*;

import java.util.UUID;

public interface IWorkflowService {
    CiJobDiscoveryVO discoverJobs(String prUrl);

    WorkflowReportVO run(WorkflowRequestDTO request);

    WorkflowReportVO getRun(UUID id);

    PageVO<WorkflowReportVO> queryPage(int limit, int offset);

    WorkflowMetricsVO metrics();

    AgentRunStartVO startAsync(WorkflowRequestDTO request);
}
