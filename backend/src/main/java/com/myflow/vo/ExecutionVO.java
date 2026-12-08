package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 对外展示的执行摘要，落库时序列化为 JSON。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ExecutionVO {
    private UUID traceId;

    private double durationMs;

    private int modelCalls;

    private int toolRounds;

    private int toolCallsUsed;

    private int toolsExecuted;

    private String finishReason;
    private String memoryStatus;
    private String memoryRepoUrl;
    private List<String> memoryIds = new ArrayList<>();
    // 预算只统计传给模型的 messages JSON 字符，不能当成精确 Token 数。
    private int historyMessagesDropped;
    private int toolResultsTruncated;
    private int modelMessageChars;
    private String contextBudgetMode;

    private List<ToolExecution> tools = new ArrayList<>();

    /** 一次执行中的工具调用摘要，只属于执行记录，因此与父类放在同一文件。 */
    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class ToolExecution {
        private int round;
        private String toolName;
        private String status;
        private boolean cached;
        private double durationMs;
    }
}
