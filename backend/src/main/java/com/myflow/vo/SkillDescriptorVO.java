package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** Skill Runtime 的能力清单；技能只能调用声明过的工具。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class SkillDescriptorVO {
    private String name;
    private String description;
    private List<String> allowedTools = new ArrayList<>();
    private int maxCalls;
    private long timeoutMs;
    private boolean parallelAllowed;
}
