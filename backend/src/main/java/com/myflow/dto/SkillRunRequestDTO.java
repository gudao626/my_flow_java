package com.myflow.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** Skill Runtime 请求；parallel=true 时，技能内部的独立工具调用并发执行。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class SkillRunRequestDTO {
    private String repoUrl;
    private boolean parallel = true;

    @Valid
    @NotEmpty
    private List<McpToolCallDTO> calls = new ArrayList<>();
}
