package com.myflow.runtime;

import java.util.Set;

/** 技能定义是运行时策略，不是模型生成的权限；工具白名单由后端代码控制。 */
public record SkillDefinition(
        String name,
        String description,
        Set<String> allowedTools,
        int maxCalls,
        long timeoutMs,
        boolean parallelAllowed) {}
