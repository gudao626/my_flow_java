package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 完整审查报告。事实字段由后端填充，模型只提供分析部分。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class ReviewReportVO {
    private UUID reviewId;

    private String createdAt;

    private String sourceUrl;

    private String headSha;

    private String baseSha;

    private String ciAssessment;

    private String summary;

    private List<ReviewFindingVO> findings = new ArrayList<>();

    private List<String> limitations = new ArrayList<>();

    private String mergeReadiness = "not_assessed";

    private int modelCalls;

    private double durationMs;

    private boolean reportSaved;

    private List<String> warnings = new ArrayList<>();
}
