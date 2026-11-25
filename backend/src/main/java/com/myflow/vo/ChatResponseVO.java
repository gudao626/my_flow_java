package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 回答是否成功与摘要是否保存分别表达，保存失败时仍保留回答。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ChatResponseVO {
    private String reply;

    private ExecutionVO execution;

    private boolean executionSaved;

    private List<String> warnings = new ArrayList<>();
}
