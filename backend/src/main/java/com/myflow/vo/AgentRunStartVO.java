package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.AllArgsConstructor;
import lombok.Data;

/** 异步 AgentRun 的启动响应；拿到 ID 后通过 SSE 订阅事件。 */
@Data
@AllArgsConstructor
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class AgentRunStartVO {
    private String agentRunId;
    private String status;
    private String eventsUrl;
}
