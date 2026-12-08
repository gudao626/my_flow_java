package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 协作图运行指标。
 * 指标来自已保存的 workflow_runs 快照，不会为了统计再次调用模型或 GitHub。
 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class WorkflowMetricsVO {
    private long totalRuns;
    private long sampledRuns;
    private long readyRuns;
    private long partialRuns;
    private long evidenceMismatchRuns;
    private long attentionRuns;
    private double averageDurationMs;
    private double averageModelCalls;
    private double stageFailureRate;
    private String latestRunAt;
    private List<StatusCount> statusBreakdown = new ArrayList<>();
    private List<String> limitations = new ArrayList<>(List.of(
            "指标基于最近 100 条工作流快照；total_runs 是数据库总量。",
            "统计描述执行完整性，不代表模型正确率、合并许可或业务成功率。"));

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class StatusCount {
        private String status;
        private long count;

        public StatusCount() {}

        public StatusCount(String status, long count) {
            this.status = status;
            this.count = count;
        }
    }
}
