package com.myflow.controller;

import com.myflow.dto.*;
import com.myflow.service.IWorkflowService;
import com.myflow.vo.*;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/workflows")
public class WorkflowController {
    private final IWorkflowService workflowService;
    private final com.myflow.service.WorkflowEvaluationService evaluationService;

    @GetMapping("/ci-jobs")
    public Result<CiJobDiscoveryVO> discoverJobs(@RequestParam("pr_url") String prUrl) {
        return Result.ok(workflowService.discoverJobs(prUrl));
    }

    @PostMapping
    public Result<WorkflowReportVO> run(@Valid @RequestBody WorkflowRequestDTO request) {
        return Result.ok(workflowService.run(request));
    }

    @GetMapping
    public Result<PageVO<WorkflowReportVO>> queryPage(
            @RequestParam(defaultValue = "5") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return Result.ok(workflowService.queryPage(limit, offset));
    }

    /** 只统计已保存快照；不执行工作流、不调用模型或 GitHub。 */
    @GetMapping("/metrics")
    public Result<WorkflowMetricsVO> metrics() {
        return Result.ok(workflowService.metrics());
    }

    @GetMapping("/{id}")
    public Result<WorkflowReportVO> getRun(@PathVariable UUID id) {
        return Result.ok(workflowService.getRun(id));
    }

    /** 只审计已保存快照；不重新执行工作流或调用上游服务。 */
    @GetMapping("/{id}/evaluation")
    public Result<WorkflowEvaluationVO> evaluate(@PathVariable UUID id) {
        return Result.ok(evaluationService.evaluate(workflowService.getRun(id)));
    }
}
