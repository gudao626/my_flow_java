package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

/** 工具执行元数据，不包含凭证、参数和代码正文。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ToolExecutionVO {
    private int round;

    private String toolName;

    private String status;

    private boolean cached;

    private double durationMs;
}
