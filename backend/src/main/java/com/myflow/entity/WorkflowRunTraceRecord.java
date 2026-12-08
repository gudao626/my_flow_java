package com.myflow.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** WorkflowRun：AgentRun 内部的一次协作图/工作流执行。 */
@Data
@TableName("workflow_run_traces")
public class WorkflowRunTraceRecord {
    @TableId(type = IdType.INPUT)
    private String id;
    private String agentRunId;
    private String workflowType;
    private String sourceUrl;
    private String status;
    private String startedAt;
    private String finishedAt;
    private Long durationMs;
    private String metadata;
}
