package com.myflow.service;

import com.myflow.vo.WorkflowEvaluationVO;
import com.myflow.vo.WorkflowReportVO;
import com.myflow.vo.ReviewReportVO;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;

/** 将工作流结果转换成可解释的 Agent 质量指标，所有规则都是本地确定性计算。 */
@Service
public class WorkflowEvaluationService {
    public WorkflowEvaluationVO evaluate(WorkflowReportVO report) {
        var result = new WorkflowEvaluationVO();
        result.setRunId(report.getRunId() == null ? "" : report.getRunId().toString());
        result.setEvaluatedAt(Instant.now().toString());
        result.setModelCalls(report.getModelCalls());
        result.setDurationMs(report.getDurationMs());

        boolean planValid = validPlan(report);
        add(result, "plan_valid", planValid ? "pass" : "fail",
                planValid ? "节点计划符合白名单和依赖顺序。" : "节点计划缺少必要节点或顺序不合法。", planValid ? 1 : 0);

        var steps = report.getSteps() == null ? List.<WorkflowReportVO.Step>of() : report.getSteps();
        long completed = steps.stream().filter(s -> "completed".equals(s.getStatus())).count();
        long observed = steps.stream().filter(s -> !"skipped".equals(s.getStatus())).count();
        double completion = observed == 0 ? 0 : (double) completed / observed;
        add(result, "stage_completion_rate", completion == 1 ? "pass" : "warning",
                "已完成阶段 " + completed + "/" + observed + "；跳过阶段不计入完成率。", completion);

        boolean versionMatched = "matched".equals(report.getVersionAssessment());
        add(result, "version_consistent", versionMatched ? "pass" : "warning",
                versionMatched ? "PR head 与指定 Job 的 SHA 一致。" : "PR 与 Job 的版本未确认或不一致。", versionMatched ? 1 : 0);

        var findingsList = report.getReview() == null || report.getReview().getFindings() == null
                ? List.<ReviewReportVO.Finding>of() : report.getReview().getFindings();
        int findings = findingsList.size();
        int cited = (int) findingsList.stream()
                .filter(f -> f.getFilename() != null && !f.getFilename().isBlank()
                        && f.getEvidence() != null && !f.getEvidence().isBlank()).count();
        double citationRate = findings == 0 ? 1 : (double) cited / findings;
        add(result, "finding_citation_rate", citationRate == 1 ? "pass" : "fail",
                "有文件名和 patch 证据的问题 " + cited + "/" + findings + "。", citationRate);

        var attentionItems = report.getAttentionItems() == null ? List.<String>of() : report.getAttentionItems();
        boolean needsHuman = !attentionItems.isEmpty()
                || !"ready_for_human_review".equals(report.getStatus());
        add(result, "human_review_required", needsHuman ? "required" : "pass",
                needsHuman ? "报告存在待确认事项，不能自动视为通过。" : "规则检查未发现额外待确认项。", needsHuman ? 1 : 0);

        boolean needsReview = needsHuman || !planValid || citationRate < 1;
        result.setOverallStatus(needsReview ? "needs_review" : "ready_for_human_review");
        result.setStatusReason(needsHuman
                ? "工作流本身已明确要求人工核验。"
                : !planValid
                ? "执行计划不符合受约束路线，需人工检查工作流配置。"
                : citationRate < 1
                ? "部分 Finding 缺少文件名或 patch 证据，需人工补核。"
                : "所有规则指标通过，但仍不判断是否可合并。");
        return result;
    }

    private boolean validPlan(WorkflowReportVO report) {
        List<String> nodes = report.getPlannedNodes();
        if (nodes == null || nodes.isEmpty() || nodes.size() > 5
                || !nodes.containsAll(List.of("pr_agent", "ci_agent", "observer"))) return false;
        if (report.getIssueUrl() != null && !report.getIssueUrl().isBlank() && !nodes.contains("issue_agent")) return false;
        if (report.getIssueUrl() == null || report.getIssueUrl().isBlank()) {
            if (nodes.contains("issue_agent")) return false;
        }
        if (new HashSet<>(nodes).size() != nodes.size()) return false;
        return nodes.indexOf("pr_agent") < nodes.indexOf("ci_agent")
                && nodes.indexOf("ci_agent") < nodes.indexOf("observer")
                && report.getPlan() != null && report.getPlan().size() == nodes.size();
    }

    private void add(WorkflowEvaluationVO result, String name, String status,
                     String detail, double value) {
        var check = new WorkflowEvaluationVO.Check();
        check.setName(name);
        check.setStatus(status);
        check.setDetail(detail);
        check.setValue(value);
        result.getChecks().add(check);
    }
}
