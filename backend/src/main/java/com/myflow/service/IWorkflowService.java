package com.myflow.service;

import com.myflow.dto.WorkflowRequestDTO;
import com.myflow.vo.*;

import java.util.UUID;

public interface IWorkflowService {
    WorkflowReportVO run(WorkflowRequestDTO request);

    WorkflowReportVO getRun(UUID id);

    PageVO<WorkflowReportVO> queryPage(int limit, int offset);
}
