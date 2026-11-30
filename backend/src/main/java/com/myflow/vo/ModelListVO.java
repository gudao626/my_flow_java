package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 模型列表响应。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ModelListVO {
    private List<ModelInfo> models = new ArrayList<>();

    /** 仅用于 models 列表的子项，放在父类中便于一起阅读，不单独建文件。 */
    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class ModelInfo {
        private String id;
        private String name;
        private String model;
        private String displayName;
        private String description;
        private boolean supportsThinking;
    }
}
