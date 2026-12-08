package com.myflow.agent;

import java.util.ArrayList;
import java.util.List;

/**
 * 受约束的工作流 Planner。
 *
 * 不让模型直接返回可执行代码，而是先把用户输入映射到有限节点集合，再校验顺序和预算。
 * 当前规则依据输入证据选择是否加入 Issue 节点；后续可以替换为结构化模型计划，但校验器不变。
 */
public final class PlannerPolicy {
    private static final List<String> ALLOWED =
            List.of("issue_agent", "pr_agent", "ci_agent", "observer");
    private static final int MAX_NODES = 5;

    private PlannerPolicy() {}

    public record Decision(List<String> nodes, List<String> descriptions, String mode) {}

    public static Decision create(String issueUrl, String prUrl, String jobUrl) {
        var nodes = new ArrayList<String>();
        var descriptions = new ArrayList<String>();
        if (issueUrl != null && !issueUrl.isBlank()) {
            nodes.add("issue_agent");
            descriptions.add("分诊用户指定的 Issue，核对需求背景和证据缺口");
        }
        // PR 和具体 Job 是当前协作接口的必填证据，因此两个节点必须执行。
        nodes.add("pr_agent");
        descriptions.add("审查 PR 差异、CI 检查和改动文件周边代码");
        nodes.add("ci_agent");
        descriptions.add("采集指定 Job 并核对提交 SHA；一致时诊断日志");
        nodes.add("observer");
        descriptions.add("Observer 汇总缺口、冲突和人工确认事项");
        Decision decision = new Decision(List.copyOf(nodes), List.copyOf(descriptions),
                issueUrl == null || issueUrl.isBlank() ? "pr_ci" : "issue_pr_ci");
        validate(decision, issueUrl, prUrl, jobUrl);
        return decision;
    }

    public static void validate(Decision decision, String issueUrl, String prUrl, String jobUrl) {
        if (decision == null || decision.nodes() == null || decision.nodes().isEmpty()
                || decision.nodes().size() > MAX_NODES)
            throw new IllegalArgumentException("Planner 节点数量超出限制");
        if (prUrl == null || prUrl.isBlank() || jobUrl == null || jobUrl.isBlank())
            throw new IllegalArgumentException("PR 和 Job 是必需证据");
        if (issueUrl == null || issueUrl.isBlank()) {
            if (decision.nodes().contains("issue_agent"))
                throw new IllegalArgumentException("没有 Issue URL 时不能规划 Issue 节点");
        } else if (!decision.nodes().contains("issue_agent")) {
            throw new IllegalArgumentException("提供 Issue URL 时必须规划 Issue 节点");
        }
        if (!decision.nodes().containsAll(List.of("pr_agent", "ci_agent", "observer")))
            throw new IllegalArgumentException("PR、CI、Observer 节点不能跳过");
        for (int i = 0; i < decision.nodes().size(); i++) {
            String node = decision.nodes().get(i);
            if (!ALLOWED.contains(node)) throw new IllegalArgumentException("未知 Planner 节点");
            if (i > 0 && decision.nodes().get(i - 1).equals("observer"))
                throw new IllegalArgumentException("Observer 必须是最后节点");
        }
        if (decision.nodes().indexOf("pr_agent") > decision.nodes().indexOf("ci_agent")
                || decision.nodes().indexOf("ci_agent") > decision.nodes().indexOf("observer"))
            throw new IllegalArgumentException("节点依赖顺序不合法");
    }

    public static Decision fixedFallback(String issueUrl) {
        // 即使 Planner 自身改坏，也保持原来可解释的安全路线。
        var nodes = new ArrayList<String>();
        var descriptions = new ArrayList<String>();
        if (issueUrl != null && !issueUrl.isBlank()) {
            nodes.add("issue_agent");
            descriptions.add("分诊用户指定的 Issue，核对需求背景和证据缺口");
        }
        nodes.addAll(List.of("pr_agent", "ci_agent", "observer"));
        descriptions.addAll(List.of("审查 PR 差异与 CI 检查", "采集指定 Job 并核对提交 SHA；一致时诊断日志",
                "Observer 汇总缺口，保留人工判断"));
        return new Decision(List.copyOf(nodes), List.copyOf(descriptions), "fixed_fallback");
    }
}
