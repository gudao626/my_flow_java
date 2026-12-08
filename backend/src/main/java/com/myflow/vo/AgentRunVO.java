package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** AgentRun、WorkflowRun、TaskRun 的可读聚合视图。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class AgentRunVO {
    private String agentRunId;
    private String agentType;
    private String sessionId;
    private String status;
    private String inputSummary;
    private String outputSummary;
    private String startedAt;
    private String finishedAt;
    private Long durationMs;
    private String errorKind;
    private WorkflowTrace workflow;
    private List<TaskTrace> tasks = new ArrayList<>();
    private List<EventTrace> events = new ArrayList<>();

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class WorkflowTrace {
        private String workflowRunId;
        private String workflowType;
        private String sourceUrl;
        private String status;
        private String startedAt;
        private String finishedAt;
        private Long durationMs;
    }

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class TaskTrace {
        private String taskRunId;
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
    }

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class EventTrace {
        private Long seq;
        private String eventType;
        private String taskName;
        private String status;
        private String message;
        private String occurredAt;
    }
}
