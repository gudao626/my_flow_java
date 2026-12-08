package com.myflow.vo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Data;

/** MCP tools/call 的可审计结果；不把内部异常原文返回给客户端。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class McpCallResultVO {
    private String toolName;
    private String status;
    private long durationMs;
    private JsonNode content;
    private String errorKind;
}
