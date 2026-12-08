package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.*;

/** 一次协作图的结果快照；子报告复用现有 VO，不复制一套审查/诊断字段。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class WorkflowReportVO {
    private UUID runId;
    private String createdAt;
    private String prUrl;
    private String jobUrl;
    private String issueUrl;
    private double durationMs;
    private boolean reportSaved;
    private List<String> warnings = new ArrayList<>();
    private List<String> plan = new ArrayList<>();
    private List<String> plannedNodes = new ArrayList<>();
    private String plannerMode = "fixed_fallback";
    /** serial_graph 兼容路径；parallel_scheduler 为异步工作台的 DAG 调度路径。 */
    private String executionMode = "serial_graph";
    private List<String> plannerWarnings = new ArrayList<>();
    /** 图内部路由字段，不写入工作流历史报告。 */
    @JsonIgnore
    private transient String nextNode;
    private List<Step> steps = new ArrayList<>();
    private ReviewReportVO review;
    private IssueTriageVO issue;
    private CiDiagnosisVO ci;
    // CI 被跳过或失败时仍保留采集到的证据；成功时证据在 ci.evidence 中。
    private CiEvidenceVO ciEvidence;
    private String status;
    private String versionAssessment = "unavailable";
    private String summary;
    private String mergeReadiness = "not_assessed";
    private int modelCalls;
    private List<String> attentionItems = new ArrayList<>();
    private List<String> limitations =
            List.of(
                    "Planner 在有限节点集合和依赖顺序内动态选择路线；Observer 为程序规则，不是自主规划模型。",
                    "Issue 由用户提供链接；同仓库不证明该 Issue 与 PR 存在 GitHub 关联或需求已实现。",
                    "只核对提供的单个 Job 与 PR head SHA；同 SHA 不证明该 Job 属于此 PR 或覆盖全部必需检查。",
                    "结果来自有界证据和不同时间的查询，不是原子快照；不自动修复、重跑 CI 或合并 PR。",
                    "正常返回的模型调用次数可汇总；异常中已发生但未返回的模型调用用量未知。");

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Step {
        private String node;
        private String status;
        private double durationMs;
        private Integer errorCode;
        private String errorKind;
        private String message;
    }
}
