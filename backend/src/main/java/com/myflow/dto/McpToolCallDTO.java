package com.myflow.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** MCP tools/call 请求；arguments 保持 JsonNode，避免把不同工具参数硬编码成 DTO。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class McpToolCallDTO {
    @NotBlank
    private String name;

    @NotNull
    private JsonNode arguments;

    /** 仅用于后端范围校验，例如 search_knowledge/repo-code。 */
    private String repoUrl;
}
