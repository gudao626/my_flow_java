package com.myflow.runtime;

import com.myflow.dto.McpToolCallDTO;
import com.myflow.dto.SkillRunRequestDTO;
import com.myflow.exception.BusinessException;
import com.myflow.runtime.ParallelTaskScheduler.TaskResult;
import com.myflow.vo.McpCallResultVO;
import com.myflow.vo.SkillDescriptorVO;
import com.myflow.vo.SkillRunVO;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

/**
 * Skill Runtime：把一组受控工具组合成可复用技能，并统一执行预算、工具白名单、超时和并发。
 */
@Service
public class SkillRuntimeService {
    private final McpRuntimeService mcp;
    private final Executor executor;
    private final Map<String, SkillDefinition> definitions;
    private final ParallelTaskScheduler scheduler;

    public SkillRuntimeService(
            McpRuntimeService mcp,
            @org.springframework.beans.factory.annotation.Qualifier("agentRunExecutor") Executor executor,
            ParallelTaskScheduler scheduler) {
        this.mcp = mcp;
        this.executor = executor;
        this.scheduler = scheduler;
        this.definitions = Map.of(
                "github-pr-evidence",
                new SkillDefinition("github-pr-evidence", "并行收集 PR 元数据、文件差异和联合审查上下文",
                        Set.of("get_github_pr", "get_github_pr_files", "get_github_pr_review_context"), 3, 30_000, true),
                "ci-diagnosis",
                new SkillDefinition("ci-diagnosis", "读取并整理一个 GitHub Actions Job 的诊断证据",
                        Set.of("get_github_ci_job"), 2, 30_000, false),
                "repository-research",
                new SkillDefinition("repository-research", "并行检索项目知识、仓库健康和长期记忆",
                        Set.of("search_knowledge", "get_repo_health", "search_project_memory"), 5, 30_000, true));
    }

    public List<SkillDescriptorVO> listSkills() {
        return definitions.values().stream().map(definition -> {
            var item = new SkillDescriptorVO();
            item.setName(definition.name()); item.setDescription(definition.description());
            item.setAllowedTools(new ArrayList<>(definition.allowedTools()));
            item.setMaxCalls(definition.maxCalls()); item.setTimeoutMs(definition.timeoutMs());
            item.setParallelAllowed(definition.parallelAllowed());
            return item;
        }).toList();
    }

    public SkillRunVO run(String skillName, SkillRunRequestDTO request) {
        var definition = definitions.get(skillName);
        if (definition == null) throw new BusinessException(404, "Skill 不存在。");
        if (request.getCalls().size() > definition.maxCalls())
            throw new BusinessException(422, "Skill 调用次数超过后端预算。");
        for (McpToolCallDTO call : request.getCalls())
            if (!definition.allowedTools().contains(call.getName()))
                throw new BusinessException(422, "该 Skill 不允许调用工具：" + call.getName());

        long started = System.nanoTime();
        List<McpCallResultVO> results;
        boolean parallel = request.isParallel() && definition.parallelAllowed() && request.getCalls().size() > 1;
        if (parallel) {
            var specs = IntStream.range(0, request.getCalls().size()).mapToObj(index ->
                    new ParallelTaskScheduler.TaskSpec<McpCallResultVO>(
                            "skill_call_" + index, Set.of(), true,
                            ignored -> mcp.call(request.getCalls().get(index).getName(),
                                    request.getCalls().get(index).getArguments(), request.getRepoUrl())))
                    .toList();
            Map<String, TaskResult<McpCallResultVO>> completed = scheduler.execute(specs, definition.timeoutMs());
            results = IntStream.range(0, request.getCalls().size())
                    .mapToObj(index -> completed.get("skill_call_" + index))
                    .map(result -> result.value() == null ? failedResult(
                            request.getCalls().get(Integer.parseInt(result.name().substring("skill_call_".length()))).getName(),
                            result.errorKind()) : result.value())
                    .toList();
        } else {
            results = request.getCalls().stream()
                    // 串行 Skill 也必须有超时边界，不能因为某个上游连接卡住而无限占用工作线程。
                    .map(call -> runWithTimeout(call, request.getRepoUrl(), definition.timeoutMs()))
                    .toList();
        }
        var response = new SkillRunVO();
        response.setSkillName(skillName);
        response.setExecutionMode(parallel ? "parallel" : "serial");
        response.setResults(new ArrayList<>(results));
        response.setStatus(results.stream().anyMatch(item -> "failed".equals(item.getStatus())) ? "partial" : "completed");
        response.setDurationMs((System.nanoTime() - started) / 1_000_000L);
        return response;
    }

    private static McpCallResultVO failedResult(String toolName, String errorKind) {
        var result = new McpCallResultVO();
        result.setToolName(toolName); result.setStatus("failed"); result.setErrorKind(errorKind);
        return result;
    }

    private McpCallResultVO runWithTimeout(McpToolCallDTO call, String repoUrl, long timeoutMs) {
        try {
            return CompletableFuture
                    .supplyAsync(() -> mcp.call(call.getName(), call.getArguments(), repoUrl), executor)
                    .orTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                    .join();
        } catch (CompletionException exception) {
            Throwable cause = exception.getCause() == null ? exception : exception.getCause();
            return failedResult(call.getName(), cause instanceof java.util.concurrent.TimeoutException
                    ? "timeout" : "scheduler_error");
        }
    }
}
