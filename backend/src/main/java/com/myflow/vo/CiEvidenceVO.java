package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 只返回脱敏后的有限片段，原始日志与临时下载地址不进入模型上下文。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class CiEvidenceVO {
    private String sourceUrl;
    private String headSha;
    private String jobName;
    private String status;
    private String conclusion;
    private String logStatus = "not_requested";
    private List<Excerpt> excerpts = new ArrayList<>();
    private List<String> limitations = new ArrayList<>();

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Excerpt {
        private String id;
        private int startLine;
        private String text;
    }
}
