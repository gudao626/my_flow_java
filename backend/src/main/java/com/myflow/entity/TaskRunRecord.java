package com.myflow.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** TaskRun：一个图节点、模型调用或工具调用的执行明细。 */
@Data
@TableName("task_runs")
public class TaskRunRecord {
    @TableId(type = IdType.INPUT)
    private String id;
    private String agentRunId;
    private String workflowRunId;
    private String taskType;
    private String taskName;
    private Integer sequenceNo;
    private String status;
    private String startedAt;
    private String finishedAt;
    private Long durationMs;
    private String inputSummary;
    private String outputSummary;
    private String errorKind;
    private String metadata;
}
