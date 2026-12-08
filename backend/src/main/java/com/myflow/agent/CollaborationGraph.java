package com.myflow.agent;

import static org.bsc.langgraph4j.StateGraph.END;
import static org.bsc.langgraph4j.StateGraph.START;

import com.myflow.common.Jsons;
import com.myflow.dto.*;
import com.myflow.exception.BusinessException;
import com.myflow.exception.BusinessException.Kind;
import com.myflow.github.*;
import com.myflow.runtime.ParallelTaskScheduler;
import com.myflow.service.*;
import com.myflow.vo.*;

import lombok.extern.slf4j.Slf4j;

import org.bsc.langgraph4j.*;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** 与 ChatGraph 独立的任务图：可选 Issue、PR、CI 专职分析节点 + 两个规则节点。 */
@Component
@Slf4j
public class CollaborationGraph {
    private final IReviewService reviews;
    private final IIssueTriageService issues;
    private final ICiDiagnosisService diagnoses;
    private final CiEvidenceCollector collector;
    private final TraceService traceService;
    private final ParallelTaskScheduler parallelScheduler;
    private final CompiledGraph<AgentState> graph;

    public CollaborationGraph(
            IReviewService reviews,
            IIssueTriageService issues,
            ICiDiagnosisService diagnoses,
            CiEvidenceCollector collector)
            throws Exception {
        this(reviews, issues, diagnoses, collector, null, null);
    }

    public CollaborationGraph(
            IReviewService reviews,
            IIssueTriageService issues,
            ICiDiagnosisService diagnoses,
            CiEvidenceCollector collector,
            TraceService traceService)
            throws Exception {
        this(reviews, issues, diagnoses, collector, traceService, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public CollaborationGraph(
            IReviewService reviews,
            IIssueTriageService issues,
            ICiDiagnosisService diagnoses,
            CiEvidenceCollector collector,
            TraceService traceService,
            ParallelTaskScheduler parallelScheduler)
            throws Exception {
        this.reviews = reviews;
        this.issues = issues;
        this.diagnoses = diagnoses;
        this.collector = collector;
        this.traceService = traceService;
        this.parallelScheduler = parallelScheduler;
        graph =
                new StateGraph<>(AgentState::new)
                        .addNode(
                                "planner",
                                (AgentState s) -> CompletableFuture.completedFuture(plan(s)))
                        .addNode(
                                "issue_agent",
                                (AgentState s) -> CompletableFuture.completedFuture(triage(s)))
                        .addNode(
                                "pr_agent",
                                (AgentState s) -> CompletableFuture.completedFuture(review(s)))
                        .addNode(
                                "ci_agent",
                                (AgentState s) -> CompletableFuture.completedFuture(diagnose(s)))
                        .addNode(
                                "observer",
                                (AgentState s) -> CompletableFuture.completedFuture(observe(s)))
                        .addEdge(START, "planner")
                        // Planner 已经校验节点顺序；图只按照它给出的下一节点路由。
                        .addConditionalEdges(
                                "planner",
                                s ->
                                        CompletableFuture.completedFuture(
                                                "issue_agent".equals(read(s).getNextNode())
                                                        ? "with_issue" : "without_issue"),
                                Map.of("without_issue", "pr_agent", "with_issue", "issue_agent"))
                        .addConditionalEdges(
                                "issue_agent",
                                s -> CompletableFuture.completedFuture(read(s).getNextNode()),
                                Map.of("pr_agent", "pr_agent", "observer", "observer"))
                        // PR 失败时直接汇总部分结果，不继续消耗 CI 分析费用。
                        .addConditionalEdges(
                                "pr_agent",
                                s ->
                                        CompletableFuture.completedFuture(
                                                "ci_agent".equals(read(s).getNextNode()) ? "continue" : "stop"),
                                Map.of("stop", "observer", "continue", "ci_agent"))
                        .addConditionalEdges(
                                "ci_agent",
                                s -> CompletableFuture.completedFuture(read(s).getNextNode()),
                                Map.of("observer", "observer"))
                        .addEdge("observer", END)
                        .compile(CompileConfig.builder().recursionLimit(10).build());
    }

    public WorkflowReportVO run(WorkflowRequestDTO request) {
        return run(request, null);
    }

    public WorkflowReportVO run(WorkflowRequestDTO request, UUID agentRunId) {
        var pr = GitHubTools.parsePr(request.getPrUrl());
        var job = CiEvidenceCollector.parse(request.getJobUrl());
        if (!pr.owner().equalsIgnoreCase(job.owner()) || !pr.repo().equalsIgnoreCase(job.repo()))
            throw new BusinessException(422, "本阶段只支持同一仓库的 PR 与 Job。");
        IssueEvidenceCollector.Issue issue = null;
        if (request.getIssueUrl() != null && !request.getIssueUrl().isBlank()) {
            issue = IssueEvidenceCollector.parse(request.getIssueUrl());
            if (!pr.owner().equalsIgnoreCase(issue.owner())
                    || !pr.repo().equalsIgnoreCase(issue.repo()))
                throw new BusinessException(422, "Issue、PR 与 Job 必须属于同一仓库。");
        }
        var report = new WorkflowReportVO();
        report.setRunId(UUID.randomUUID());
        report.setCreatedAt(Instant.now().toString());
        report.setPrUrl(pr.url());
        report.setJobUrl(job.url());
        if (issue != null) report.setIssueUrl(issue.url());
        long started = System.nanoTime();
        var context = Jsons.obj();
        context.set("report", Jsons.MAPPER.valueToTree(report));
        UUID workflowRunId = traceService == null || agentRunId == null ? null
                : traceService.startWorkflowRun(agentRunId, "collaboration_graph", report.getPrUrl());
        if (agentRunId != null) context.put("trace_agent_run_id", agentRunId.toString());
        if (workflowRunId != null) context.put("trace_workflow_run_id", workflowRunId.toString());
        try {
            var state = graph.invoke(GraphInput.args(Map.of("context", context)), RunnableConfig.empty())
                    .orElseThrow(() -> new BusinessException(502, "协作图没有返回结果。"));
            report = read(state);
            report.setDurationMs(ChatGraph.elapsed(started));
            if (traceService != null && agentRunId != null)
                traceService.completeWorkflow(agentRunId, workflowRunId, report.getStatus());
            return report;
        } catch (RuntimeException exception) {
            if (traceService != null && agentRunId != null)
                traceService.completeWorkflow(agentRunId, workflowRunId, "failed");
            throw exception;
        }
    }

    /**
     * 新异步工作台使用的并行入口：Issue 与 PR 没有数据依赖时并发，CI 等待 PR，Observer 最后汇总。
     * 旧 run() 保留 LangGraph 串行路径，保证已有脚本、历史行为和测试兼容。
     */
    public WorkflowReportVO runParallel(WorkflowRequestDTO request, UUID agentRunId) {
        if (parallelScheduler == null) return run(request, agentRunId);
        var pr = GitHubTools.parsePr(request.getPrUrl());
        var job = CiEvidenceCollector.parse(request.getJobUrl());
        if (!pr.owner().equalsIgnoreCase(job.owner()) || !pr.repo().equalsIgnoreCase(job.repo()))
            throw new BusinessException(422, "本阶段只支持同一仓库的 PR 与 Job。");
        IssueEvidenceCollector.Issue issue = null;
        if (request.getIssueUrl() != null && !request.getIssueUrl().isBlank()) {
            issue = IssueEvidenceCollector.parse(request.getIssueUrl());
            if (!pr.owner().equalsIgnoreCase(issue.owner()) || !pr.repo().equalsIgnoreCase(issue.repo()))
                throw new BusinessException(422, "Issue、PR 与 Job 必须属于同一仓库。");
        }
        var report = new WorkflowReportVO();
        report.setRunId(UUID.randomUUID()); report.setCreatedAt(Instant.now().toString());
        report.setPrUrl(pr.url()); report.setJobUrl(job.url());
        if (issue != null) report.setIssueUrl(issue.url());
        report.setExecutionMode("parallel_scheduler");
        long started = System.nanoTime();
        UUID workflowRunId = traceService == null || agentRunId == null ? null
                : traceService.startWorkflowRun(agentRunId, "parallel_collaboration_graph", report.getPrUrl());
        AtomicInteger sequence = new AtomicInteger();

        // Planner 仍然是程序约束节点；并行只发生在已验证的执行阶段。
        UUID plannerTask = startTraceTask(agentRunId, workflowRunId, sequence, "planner", "Planner 计划节点");
        PlannerPolicy.Decision decision;
        try {
            decision = PlannerPolicy.create(report.getIssueUrl(), report.getPrUrl(), report.getJobUrl());
            report.setPlannerMode(decision.mode());
            report.setPlannedNodes(decision.nodes()); report.setPlan(decision.descriptions());
            step(report, "planner", "completed", System.nanoTime(), null,
                    "受约束 Planner 已生成并校验；Issue/PR 可并发，CI 等待 PR。");
            completeTraceTask(agentRunId, plannerTask, "completed", "并行计划已生成", null);
        } catch (RuntimeException exception) {
            decision = PlannerPolicy.fixedFallback(report.getIssueUrl());
            report.setPlannerMode(decision.mode()); report.setPlannedNodes(decision.nodes());
            report.setPlan(decision.descriptions());
            report.getPlannerWarnings().add("Planner 计划未通过校验，已回退安全固定路线。");
            step(report, "planner", "fallback", System.nanoTime(), null, "计划校验失败，使用安全固定路线。");
            completeTraceTask(agentRunId, plannerTask, "fallback", "已回退固定计划", exception.getClass().getSimpleName());
        }

        // Lambda 任务只捕获不可变输入。report 会在 Observer 汇总后重新绑定，不能直接被 Lambda 捕获。
        final String issueUrl = request.getIssueUrl();
        final String prUrl = report.getPrUrl();
        final String jobUrl = report.getJobUrl();
        List<ParallelTaskScheduler.TaskSpec<Object>> specs = new ArrayList<>();
        if (issue != null) {
            specs.add(new ParallelTaskScheduler.TaskSpec<>("issue_agent", Set.of(), true,
                    ignored -> executeIssueStage(issueUrl, agentRunId, workflowRunId, sequence)));
        }
        specs.add(new ParallelTaskScheduler.TaskSpec<>("pr_agent", Set.of(), true,
                ignored -> executeReviewStage(prUrl, agentRunId, workflowRunId, sequence)));
        specs.add(new ParallelTaskScheduler.TaskSpec<>("ci_agent", Set.of("pr_agent"), false,
                dependencies -> executeCiStage(jobUrl,
                        (ReviewReportVO) dependencies.get("pr_agent").value(),
                        agentRunId, workflowRunId, sequence)));
        var results = parallelScheduler.execute(specs, 120_000L);

        mergeParallelIssue(report, results.get("issue_agent"));
        mergeParallelReview(report, results.get("pr_agent"));
        mergeParallelCi(report, results.get("ci_agent"));

        // Observer 只读已完成的阶段结果，保持规则汇总，不再调用模型。
        var observerContext = Jsons.obj();
        observerContext.set("report", Jsons.MAPPER.valueToTree(report));
        if (agentRunId != null) observerContext.put("trace_agent_run_id", agentRunId.toString());
        if (workflowRunId != null) observerContext.put("trace_workflow_run_id", workflowRunId.toString());
        observerContext.put("trace_task_seq", sequence.get());
        var observerState = new AgentState(Map.of("context", observerContext));
        // observe() 自己通过 traceTask 创建 Observer TaskRun，避免重复记录同一个节点。
        var observed = observe(observerState);
        report = Jsons.MAPPER.convertValue(((com.fasterxml.jackson.databind.node.ObjectNode)
                observed.get("context")).get("report"), WorkflowReportVO.class);
        report.setExecutionMode("parallel_scheduler");
        report.setDurationMs(ChatGraph.elapsed(started));
        if (traceService != null && agentRunId != null)
            traceService.completeWorkflow(agentRunId, workflowRunId, report.getStatus());
        return report;
    }

    private IssueTriageVO executeIssueStage(String issueUrl, UUID agentRunId, UUID workflowRunId, AtomicInteger sequence) {
        UUID task = startTraceTask(agentRunId, workflowRunId, sequence, "issue_agent", "Issue 分诊");
        try {
            var request = new IssueTriageDTO(); request.setIssueUrl(issueUrl);
            var result = issues.triage(request);
            completeTraceTask(agentRunId, task, "completed", "Issue 分诊完成", null);
            return result;
        } catch (RuntimeException exception) {
            completeTraceTask(agentRunId, task, "failed", null, exception.getClass().getSimpleName());
            throw exception;
        }
    }

    private ReviewReportVO executeReviewStage(String prUrl, UUID agentRunId, UUID workflowRunId, AtomicInteger sequence) {
        UUID task = startTraceTask(agentRunId, workflowRunId, sequence, "pr_agent", "PR 审查");
        try {
            var request = new ReviewRequestDTO(); request.setPrUrl(prUrl);
            var result = reviews.createReview(request);
            completeTraceTask(agentRunId, task, "completed", "PR 审查完成", null);
            return result;
        } catch (RuntimeException exception) {
            completeTraceTask(agentRunId, task, "failed", null, exception.getClass().getSimpleName());
            throw exception;
        }
    }

    private CiStageResult executeCiStage(String jobUrl, ReviewReportVO review, UUID agentRunId,
                                         UUID workflowRunId, AtomicInteger sequence) {
        UUID task = startTraceTask(agentRunId, workflowRunId, sequence, "ci_agent", "CI 诊断");
        try {
            var evidence = collector.collect(jobUrl);
            String sha = evidence.getHeadSha();
            CiStageResult result;
            if (sha == null || !sha.matches("[a-fA-F0-9]{40}"))
                result = new CiStageResult("unavailable", evidence, null);
            else if (review == null || !sha.equalsIgnoreCase(review.getHeadSha()))
                result = new CiStageResult("version_mismatch", evidence, null);
            else
                result = new CiStageResult("completed", evidence, diagnoses.diagnoseEvidence(evidence));
            completeTraceTask(agentRunId, task, result.status(), "CI 节点完成", null);
            return result;
        } catch (RuntimeException exception) {
            completeTraceTask(agentRunId, task, "failed", null, exception.getClass().getSimpleName());
            throw exception;
        }
    }

    private record CiStageResult(String status, CiEvidenceVO evidence, CiDiagnosisVO diagnosis) {}

    private void mergeParallelIssue(WorkflowReportVO report, ParallelTaskScheduler.TaskResult<Object> result) {
        if (result == null) return;
        if (result.completed()) {
            report.setIssue((IssueTriageVO) result.value());
            addResultStep(report, "issue_agent", "completed", result, "Issue 分诊已返回；关联关系仍需人工核对。");
        } else addResultStep(report, "issue_agent", result.status(), result, "Issue 分诊未完成。");
    }

    private void mergeParallelReview(WorkflowReportVO report, ParallelTaskScheduler.TaskResult<Object> result) {
        if (result == null) return;
        if (result.completed()) {
            report.setReview((ReviewReportVO) result.value());
            addResultStep(report, "pr_agent", "completed", result, "PR 分析已返回，结论仍需核验。");
        } else addResultStep(report, "pr_agent", result.status(), result, "PR 审查未完成。");
    }

    private void mergeParallelCi(WorkflowReportVO report, ParallelTaskScheduler.TaskResult<Object> result) {
        if (result == null) return;
        if (result.completed()) {
            var ci = (CiStageResult) result.value();
            report.setCiEvidence(ci.evidence());
            report.setCi(ci.diagnosis());
            addResultStep(report, "ci_agent", ci.status(), result,
                    "completed".equals(ci.status()) ? "同提交的 CI 分析已返回。" : "CI 证据未满足联合分析条件。");
        } else addResultStep(report, "ci_agent", result.status(), result, "CI 诊断因依赖失败或调度异常未完成。");
    }

    private static void addResultStep(WorkflowReportVO report, String node, String status,
                                      ParallelTaskScheduler.TaskResult<?> result, String message) {
        var item = new WorkflowReportVO.Step(); item.setNode(node); item.setStatus(status);
        item.setDurationMs(result.durationMs()); item.setErrorCode(result.errorCode());
        item.setErrorKind(result.errorKind()); item.setMessage(message); report.getSteps().add(item);
    }

    private UUID startTraceTask(UUID agentRunId, UUID workflowRunId, AtomicInteger sequence,
                                String type, String name) {
        if (traceService == null || agentRunId == null) return null;
        return traceService.startTask(agentRunId, workflowRunId, type, name,
                sequence.incrementAndGet(), type);
    }

    private void completeTraceTask(UUID agentRunId, UUID taskId, String status, String output, String errorKind) {
        if (traceService != null && taskId != null)
            traceService.completeTask(agentRunId, taskId, status, output, errorKind);
    }

    private Map<String, Object> plan(AgentState state) {
        var r = read(state);
        long start = System.nanoTime();
        UUID taskId = traceTask(state, "planner", "Planner 计划节点");
        PlannerPolicy.Decision decision;
        try {
            decision = PlannerPolicy.create(r.getIssueUrl(), r.getPrUrl(), r.getJobUrl());
            r.setPlannerMode(decision.mode());
            step(r, "planner", "completed", start, null,
                    "受约束 Planner 已生成并校验计划；不允许未知节点或超出调用预算。");
            traceTaskDone(state, taskId, "completed", "计划已生成", null);
        } catch (RuntimeException e) {
            decision = PlannerPolicy.fixedFallback(r.getIssueUrl());
            r.setPlannerMode(decision.mode());
            r.getPlannerWarnings().add("Planner 计划未通过校验，已回退安全固定路线。");
            step(r, "planner", "fallback", start, null, "计划校验失败，使用安全固定路线。");
            traceTaskDone(state, taskId, "fallback", "已回退固定计划", e.getClass().getSimpleName());
        }
        r.setPlannedNodes(decision.nodes());
        r.setPlan(decision.descriptions());
        r.setNextNode(decision.nodes().get(0));
        return write(state, r);
    }

    private Map<String, Object> triage(AgentState state) {
        var r = read(state);
        long start = System.nanoTime();
        UUID taskId = traceTask(state, "issue_agent", "Issue 分诊");
        try {
            var request = new IssueTriageDTO();
            request.setIssueUrl(r.getIssueUrl());
            // 复用独立分诊接口的证据采集、结构化输出校验和子报告保存。
            r.setIssue(issues.triage(request));
            step(r, "issue_agent", "completed", start, null, "Issue 分诊已返回；关联关系仍需人工核对。");
            traceTaskDone(state, taskId, "completed", "Issue 分诊完成", null);
        } catch (RuntimeException e) {
            failed(r, "issue_agent", start, e);
            traceTaskDone(state, taskId, "failed", null, e.getClass().getSimpleName());
        }
        r.setNextNode("pr_agent");
        return write(state, r);
    }

    private Map<String, Object> review(AgentState state) {
        var r = read(state);
        long start = System.nanoTime();
        UUID taskId = traceTask(state, "pr_agent", "PR 审查");
        try {
            var request = new ReviewRequestDTO();
            request.setPrUrl(r.getPrUrl());
            r.setReview(reviews.createReview(request));
            step(r, "pr_agent", "completed", start, null, "PR 分析已返回，结论仍需核验。");
            traceTaskDone(state, taskId, "completed", "PR 审查完成", null);
        } catch (RuntimeException e) {
            failed(r, "pr_agent", start, e);
            traceTaskDone(state, taskId, "failed", null, e.getClass().getSimpleName());
            step(r, "ci_agent", "skipped", System.nanoTime(), null, "PR 分析失败，图将直接进入 Observer。");
        }
        r.setNextNode(r.getReview() == null ? "observer" : "ci_agent");
        return write(state, r);
    }

    private Map<String, Object> diagnose(AgentState state) {
        var r = read(state);
        long start = System.nanoTime();
        UUID taskId = traceTask(state, "ci_agent", "CI 诊断");
        try {
            var evidence = collector.collect(r.getJobUrl());
            r.setCiEvidence(evidence);
            String sha = evidence.getHeadSha();
            if (sha == null || !sha.matches("[a-fA-F0-9]{40}")) {
                step(r, "ci_agent", "unavailable", start, null, "未取得 Job 的提交版本，不调用 CI 模型。");
            } else if (!sha.equalsIgnoreCase(r.getReview().getHeadSha())) {
                step(
                        r,
                        "ci_agent",
                        "version_mismatch",
                        start,
                        null,
                        "Job SHA 与 PR head SHA 不一致，跳过 CI 模型分析。");
            } else {
                // 复用已采集证据，不再次查询 GitHub；调用与独立 CI 页面相同的分析/引用校验。
                r.setCi(diagnoses.diagnoseEvidence(evidence));
                r.setCiEvidence(null);
                step(r, "ci_agent", "completed", start, null, "同提交的 CI 分析已返回。");
            }
            traceTaskDone(state, taskId, "completed", "CI 节点完成", null);
        } catch (RuntimeException e) {
            failed(r, "ci_agent", start, e);
            traceTaskDone(state, taskId, "failed", null, e.getClass().getSimpleName());
        }
        r.setNextNode("observer");
        return write(state, r);
    }

    private Map<String, Object> observe(AgentState state) {
        var r = read(state);
        long start = System.nanoTime();
        UUID taskId = traceTask(state, "observer", "Observer 汇总");
        // 只累计成功返回的子报告；异常中可能已产生的模型请求无法准确统计。
        r.setModelCalls(
                (r.getIssue() == null ? 0 : r.getIssue().getModelCalls())
                        + (r.getReview() == null ? 0 : r.getReview().getModelCalls())
                        + (r.getCi() == null ? 0 : r.getCi().getModelCalls()));
        if (r.getIssueUrl() != null) {
            if (r.getIssue() == null)
                r.getAttentionItems().add("Issue 分诊失败；无法核对该需求背景，请人工查看原始 Issue。");
            else if (r.getIssue().getAnalysis() == null)
                r.getAttentionItems().add("Issue 证据不足，未得到分诊分析；请人工补充需求背景。");
            // 同仓库只是来源约束，不是 GitHub Issue 与 PR 的真实关联证明。
            r.getAttentionItems().add("Issue 由用户指定；尚未验证它与此 PR 的实际关联或需求完成情况。");
        }
        if (r.getReview() == null) {
            r.setStatus("partial");
            r.getAttentionItems().add("PR 节点失败，CI 已跳过；请查看阶段错误后手动重试。");
        } else {
            var review = r.getReview();
            var evidence = r.getCi() == null ? r.getCiEvidence() : r.getCi().getEvidence();
            String sha = evidence == null ? null : evidence.getHeadSha();
            if (sha != null && sha.matches("[a-fA-F0-9]{40}"))
                r.setVersionAssessment(
                        sha.equalsIgnoreCase(review.getHeadSha()) ? "matched" : "mismatched");
            if (!"matched".equals(r.getVersionAssessment()))
                r.getAttentionItems().add("PR 与指定 Job 的同版本关系未确认，不能合并解读两份结果。");
            if (!review.getFindings().isEmpty())
                r.getAttentionItems().add("PR 报告有 " + review.getFindings().size() + " 条待人工核验的问题。");
            if (review.getLimitations().stream()
                    .anyMatch(x -> x.contains("部分文件差异") || x.contains("文件列表为空")))
                r.getAttentionItems().add("PR 差异片段存在缺失或截断，不能把零问题当成完整审查。");
            if (!"observed_success".equals(review.getCiAssessment()))
                r.getAttentionItems()
                        .add("PR 当前读取的 CI 评估为 " + review.getCiAssessment() + "，需核对完整检查。");
            if (evidence != null
                    && Set.of("failure", "timed_out", "startup_failure")
                            .contains(Objects.toString(evidence.getConclusion(), "")))
                r.getAttentionItems().add("指定 Job 观察到失败或超时，诊断建议不代表已经修复。");
            else if (evidence != null
                    && (!"completed".equals(evidence.getStatus())
                            || !"success".equals(evidence.getConclusion())))
                r.getAttentionItems().add("指定 Job 尚未观察到已完成且成功的结果。");
            if (r.getCi() == null || "insufficient_evidence".equals(r.getCi().getDiagnosisStatus()))
                r.getAttentionItems().add("CI 诊断未完成或证据不足，请检查阶段状态和采集限制。");
            boolean failed = r.getSteps().stream().anyMatch(s -> "failed".equals(s.getStatus()));
            r.setStatus(
                    failed
                            ? "partial"
                            : "mismatched".equals(r.getVersionAssessment())
                                    ? "evidence_mismatch"
                                    : r.getAttentionItems().isEmpty()
                                            ? "ready_for_human_review"
                                            : "needs_attention");
        }
        // 无论 PR 阶段成功与否，都检查已返回的子报告是否单独保存。
        if (r.getIssue() != null && !r.getIssue().isReportSaved()
                || r.getReview() != null && !r.getReview().isReportSaved()
                || r.getCi() != null && !r.getCi().isReportSaved())
            r.getWarnings().add("部分子报告未单独保存；本次工作流仍保留已返回的子报告快照。");
        r.setSummary(
                "ready_for_human_review".equals(r.getStatus())
                        ? "有限证据已整理，请人工复核；未评估是否可合并。"
                        : "存在失败阶段或待确认事项，请结合子报告核验；未评估是否可合并。");
        step(r, "observer", "completed", start, null, "规则核验已完成，不调用模型，不授权合并。");
        traceTaskDone(state, taskId, "completed", "Observer 汇总完成", null);
        r.setNextNode(null);
        return write(state, r);
    }

    private UUID traceTask(AgentState state, String taskType, String taskName) {
        if (traceService == null || !state.context().hasNonNull("trace_agent_run_id")) return null;
        UUID agentId = UUID.fromString(state.context().path("trace_agent_run_id").asText());
        UUID workflowId = state.context().hasNonNull("trace_workflow_run_id")
                ? UUID.fromString(state.context().path("trace_workflow_run_id").asText()) : null;
        int sequence = state.context().path("trace_task_seq").asInt() + 1;
        state.context().put("trace_task_seq", sequence);
        return traceService.startTask(agentId, workflowId, "graph_node", taskName, sequence, taskType);
    }

    private void traceTaskDone(AgentState state, UUID taskId, String status, String output, String errorKind) {
        if (traceService == null || taskId == null) return;
        traceService.completeTask(UUID.fromString(state.context().path("trace_agent_run_id").asText()),
                taskId, status, output, errorKind);
    }

    private static WorkflowReportVO read(AgentState state) {
        var report = Jsons.MAPPER.convertValue(state.context().get("report"), WorkflowReportVO.class);
        // next_node 是图内部路由状态，和对外报告分开保存，避免序列化过滤后丢失路由。
        report.setNextNode(state.context().path("next_node").asText(null));
        return report;
    }

    private static Map<String, Object> write(AgentState state, WorkflowReportVO report) {
        // LangGraph 节点返回的是新的 context；必须保留 trace_* 字段和任务序号，
        // 否则 planner 之后的节点会失去 AgentRun/WorkflowRun 关联，SSE 也只能看到第一步。
        var context = state.context().deepCopy();
        context.set("report", Jsons.MAPPER.valueToTree(report));
        context.put("next_node", report.getNextNode());
        return Map.of("context", context);
    }

    private static void failed(WorkflowReportVO r, String node, long start, RuntimeException e) {
        Kind kind = e instanceof BusinessException b ? b.getKind() : Kind.UNCLASSIFIED;
        log.warn(
                "Workflow stage failed runId={} node={} kind={} type={}",
                r.getRunId(),
                node,
                kind,
                e.getClass().getSimpleName());
        // 只保存后端枚举与固定提示；不把上游响应、模型原文或异常 message 写入历史。
        var stage =
                step(
                        r,
                        node,
                        "failed",
                        start,
                        e instanceof BusinessException b ? b.getStatus() : 500,
                        safeFailureMessage(kind));
        stage.setErrorKind(kind.name().toLowerCase(Locale.ROOT));
    }

    private static String safeFailureMessage(Kind kind) {
        return switch (kind) {
            case GITHUB_ACCESS_DENIED -> "GitHub 拒绝读取审查证据；检查 Token、仓库权限或速率限制。";
            case GITHUB_EVIDENCE_UNAVAILABLE -> "GitHub 审查证据不可用；检查上游状态后重试。";
            case PR_VERSION_CHANGED -> "查询期间 PR 版本变化；请以新提交重新运行。";
            case MODEL_OUTPUT_INVALID -> "模型输出未通过结构或原文引用校验；查看差异截断情况后重试。";
            case MODEL_UPSTREAM_UNAVAILABLE -> "模型服务请求失败或超时；检查模型服务状态。";
            case MODEL_CONFIGURATION_INVALID -> "模型配置不可用；检查 .env 并重启后端。";
            case UNCLASSIFIED -> "阶段失败；原因尚未分类，请查看服务端日志。";
        };
    }

    private static WorkflowReportVO.Step step(
            WorkflowReportVO r,
            String node,
            String status,
            long start,
            Integer code,
            String message) {
        var step = new WorkflowReportVO.Step();
        step.setNode(node);
        step.setStatus(status);
        step.setDurationMs(ChatGraph.elapsed(start));
        step.setErrorCode(code);
        step.setMessage(message);
        r.getSteps().add(step);
        return step;
    }
}
