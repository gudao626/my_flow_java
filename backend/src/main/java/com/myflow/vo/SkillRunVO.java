package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 一次 Skill Runtime 执行的聚合结果。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class SkillRunVO {
    private String skillName;
    private String status;
    private String executionMode;
    private long durationMs;
    private List<McpCallResultVO> results = new ArrayList<>();
}
