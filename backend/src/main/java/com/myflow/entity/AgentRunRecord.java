package com.myflow.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** AgentRun：一次用户触发的完整 Agent 执行。 */
@Data
@TableName("agent_runs")
public class AgentRunRecord {
    @TableId(type = IdType.INPUT)
    private String id;
    private String agentType;
    private String sessionId;
    private String status;
    private String inputSummary;
    private String outputSummary;
    private String startedAt;
    private String finishedAt;
    private Long durationMs;
    private String errorKind;
    private String metadata;
}
