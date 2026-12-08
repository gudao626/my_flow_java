package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 对已保存工作流做确定性质量审计；不是模型评分，也不代表 PR 可以合并。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class WorkflowEvaluationVO {
    private String runId;
    private String evaluatedAt;
    private String overallStatus;
    private String statusReason;
    private int modelCalls;
    private double durationMs;
    private List<Check> checks = new ArrayList<>();
    private List<String> limitations = new ArrayList<>(List.of(
            "这是对已保存报告的规则审计，不会重新调用模型、GitHub 或协作图。",
            "指标反映证据与执行完整性，不判断模型解释是否语义正确，也不授权合并。"));

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Check {
        private String name;
        private String status;
        private String detail;
        private double value;
    }
}
