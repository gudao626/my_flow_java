package com.myflow.vo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Data;

/** MCP tools/list 对外返回的工具能力描述。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class McpToolDescriptorVO {
    private String name;
    private String description;
    private JsonNode inputSchema;
    private String source = "local_tool_registry";
}
