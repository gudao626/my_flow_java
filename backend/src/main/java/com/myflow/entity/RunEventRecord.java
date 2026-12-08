package com.myflow.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** SSE 与历史回放共用的事件表；seq 是全局递增游标，便于 Last-Event-ID 续传。 */
@Data
@TableName("run_events")
public class RunEventRecord {
    @TableId(type = IdType.INPUT)
    private String id;
    private Long seq;
    private String agentRunId;
    private String workflowRunId;
    private String taskRunId;
    private String eventType;
    private String taskName;
    private String status;
    private String message;
    private String occurredAt;
    private String payload;
}
