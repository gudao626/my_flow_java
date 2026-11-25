package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

/** 模型配置的公开信息，不返回 API Key。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ModelInfoVO {
    private String id;

    private String name;

    private String model;

    private String displayName;

    private String description;

    private boolean supportsThinking;
}
