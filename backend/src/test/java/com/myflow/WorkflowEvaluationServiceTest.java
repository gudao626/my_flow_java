package com.myflow;

import com.myflow.service.WorkflowEvaluationService;
import com.myflow.vo.WorkflowReportVO;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 只验证本地规则，不启动 Spring、不访问 MySQL、GitHub 或模型。 */
class WorkflowEvaluationServiceTest {
    private WorkflowReportVO report() {
        var report = new WorkflowReportVO();
        report.setPlannedNodes(List.of("pr_agent", "ci_agent", "observer"));
        report.setPlan(List.of("分析 PR", "诊断 CI", "汇总证据"));
        report.setStatus("ready_for_human_review");
        report.setVersionAssessment("matched");
        report.setSteps(List.of(step("pr_agent"), step("ci_agent"), step("observer")));
        return report;
    }

    private WorkflowReportVO.Step step(String node) {
        var step = new WorkflowReportVO.Step();
        step.setNode(node);
        step.setStatus("completed");
        return step;
    }

    @Test
    void completeSnapshotPassesDeterministicChecks() {
        var result = new WorkflowEvaluationService().evaluate(report());
        assertEquals("ready_for_human_review", result.getOverallStatus());
        assertEquals("pass", result.getChecks().get(0).getStatus());
    }

    @Test
    void attentionItemMakesResultNeedsReview() {
        var report = report();
        report.setAttentionItems(List.of("CI 日志缺失"));
        var result = new WorkflowEvaluationService().evaluate(report);
        assertEquals("needs_review", result.getOverallStatus());
    }
}
