package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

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
    private String codeContextStatus = "not_attempted";
    private List<CodeReference> codeReferences = new ArrayList<>();

    private String summary;

    private List<Finding> findings = new ArrayList<>();

    private List<String> limitations = new ArrayList<>();

    private String mergeReadiness = "not_assessed";

    private int modelCalls;

    private double durationMs;

    private boolean reportSaved;

    private List<String> warnings = new ArrayList<>();

    /** 持久化可核对的提交链接和行号，不把文件正文复制进报告表。 */
    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class CodeReference {
        private String filename;
        private String sourceUrl;
        private int startLine;
        private int endLine;
    }

    /** 模型输出与页面展示共用的问题条目，避免两份相同字段和逐字段转换。 ModelReviewDTO 通过 @Valid 校验本类；完整报告的 SHA、CI 等事实仍由后端填写。 */
    @Data
    public static class Finding {
        @NotNull
        @Pattern(regexp = "high|medium|low")
        private String severity;

        @NotBlank
        @Size(max = 1000)
        private String filename;

        @NotBlank
        @Size(max = 200)
        private String title;

        @NotBlank
        @Size(max = 2000)
        private String explanation;

        @NotBlank
        @Size(min = 3, max = 1000)
        private String evidence;

        @NotBlank
        @Size(max = 2000)
        private String suggestion;
    }
}
