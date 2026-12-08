package com.myflow.runtime;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * 有界 DAG 调度器：同一层无依赖任务并发执行，依赖任务等待上游完成；失败依赖默认让下游
 * skipped，但可通过 allowFailedDependencies=true 让 Observer 类汇总节点继续运行。
 */
@Component
@Slf4j
public class ParallelTaskScheduler {
    private final Executor executor;

    public ParallelTaskScheduler(@Qualifier("agentRunExecutor") Executor executor) {
        this.executor = executor;
    }

    public record TaskSpec<T>(String name, Set<String> dependencies,
                              boolean allowFailedDependencies,
                              Function<Map<String, TaskResult<T>>, T> action) {}

    public record TaskResult<T>(String name, String status, T value,
                                Integer errorCode, String errorKind, long durationMs) {
        public boolean completed() { return "completed".equals(status); }
    }

    public <T> Map<String, TaskResult<T>> execute(List<TaskSpec<T>> specs, long timeoutMs) {
        validate(specs);
        Map<String, TaskSpec<T>> byName = new LinkedHashMap<>();
        specs.forEach(spec -> byName.put(spec.name(), spec));
        Set<String> pending = new LinkedHashSet<>(byName.keySet());
        Map<String, TaskResult<T>> results = new LinkedHashMap<>();
        while (!pending.isEmpty()) {
            List<String> ready = pending.stream()
                    .filter(name -> byName.get(name).dependencies().stream().allMatch(results::containsKey))
                    .toList();
            if (ready.isEmpty()) throw new IllegalArgumentException("并行任务依赖存在环或无法满足。");
            Map<String, TaskResult<T>> snapshot = Collections.unmodifiableMap(new LinkedHashMap<>(results));
            List<String> runnable = new ArrayList<>();
            for (String name : ready) {
                var spec = byName.get(name);
                boolean failedDependency = spec.dependencies().stream()
                        .map(results::get).anyMatch(result -> !result.completed());
                if (failedDependency && !spec.allowFailedDependencies()) {
                    results.put(name, new TaskResult<>(name, "skipped", null, null,
                            "dependency_failed", 0L));
                    pending.remove(name);
                } else runnable.add(name);
            }
            List<CompletableFuture<TaskResult<T>>> futures = new ArrayList<>();
            for (String name : runnable) {
                var spec = byName.get(name);
                futures.add(CompletableFuture.supplyAsync(() -> runOne(spec, snapshot), executor)
                        .orTimeout(timeoutMs, TimeUnit.MILLISECONDS));
            }
            for (int i = 0; i < runnable.size(); i++) {
                String name = runnable.get(i);
                try {
                    results.put(name, futures.get(i).join());
                } catch (RuntimeException exception) {
                    Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                    results.put(name, new TaskResult<>(name, "failed", null, null,
                            cause instanceof java.util.concurrent.TimeoutException ? "timeout" : "scheduler_error", timeoutMs));
                }
                pending.remove(name);
            }
        }
        return results;
    }

    private <T> TaskResult<T> runOne(TaskSpec<T> spec, Map<String, TaskResult<T>> snapshot) {
        long started = System.nanoTime();
        try {
            return new TaskResult<>(spec.name(), "completed", spec.action().apply(snapshot), null, null,
                    (System.nanoTime() - started) / 1_000_000L);
        } catch (RuntimeException exception) {
            var business = exception instanceof com.myflow.exception.BusinessException
                    ? (com.myflow.exception.BusinessException) exception : null;
            return new TaskResult<>(spec.name(), "failed", null,
                    business == null ? 500 : business.getStatus(),
                    business == null ? "unclassified" : business.getKind().name().toLowerCase(Locale.ROOT),
                    (System.nanoTime() - started) / 1_000_000L);
        }
    }

    private static <T> void validate(List<TaskSpec<T>> specs) {
        if (specs == null || specs.isEmpty() || specs.size() > 32)
            throw new IllegalArgumentException("并行任务数量必须在 1～32 之间。");
        Set<String> names = new HashSet<>();
        for (var spec : specs) {
            if (spec == null || spec.name() == null || spec.name().isBlank() || !names.add(spec.name()))
                throw new IllegalArgumentException("并行任务名称为空或重复。");
            if (spec.action() == null) throw new IllegalArgumentException("并行任务缺少执行函数。");
        }
        for (var spec : specs)
            if (spec.dependencies() == null || !names.containsAll(spec.dependencies()))
                throw new IllegalArgumentException("并行任务依赖不存在。");
    }
}
