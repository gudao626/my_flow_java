package com.myflow.vo;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 一份完整分诊报告；小型子结构放在同一文件，避免为每个字段组合单独建类。 */
@Data
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class IssueTriageVO {
    private UUID triageId;
    private String createdAt;
    private double durationMs;
    private boolean reportSaved;
    private List<String> warnings = new ArrayList<>();
    private String triageStatus;
    private int modelCalls;
    private Evidence evidence;
    private Analysis analysis;

    /** GitHub 事实由程序采集；模型不能填写或覆盖这部分。 */
    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Evidence {
        private String sourceUrl;
        private String fetchedAt;
        private String issueUpdatedAt;
        private long issueNumber;
        private String title;
        private String state;
        private String status = "unavailable";
        private boolean bodyTruncated;
        private List<String> labels = new ArrayList<>();
        private List<String> assignees = new ArrayList<>();
        private List<Source> sources = new ArrayList<>();
        private List<String> limitations = new ArrayList<>();
    }

    @Data
    public static class Source {
        private String id;
        private String kind;
        private String text;
    }

    /** 模型只能生成 Analysis，不允许返回整个 IssueTriageVO。 */
    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Analysis {
        @NotBlank
        @Size(max = 3000)
        private String summary;

        @NotNull @Valid private Decision category;
        @NotNull @Valid private Decision priority;
        @NotNull @Valid private Decision complexity;

        @NotNull
        @Size(max = 6)
        private List<@NotBlank @Size(max = 500) String> actionItems;

        @NotNull
        @Size(max = 6)
        private List<@NotBlank @Size(max = 500) String> missingInformation;
    }

    /** 三个维度共用结构，允许值分别在 Service 中校验，且每项必须引用证据。 */
    @Data
    public static class Decision {
        @NotBlank
        @Size(max = 30)
        private String value;

        @NotBlank
        @Size(max = 1500)
        private String explanation;

        @NotNull
        @Size(min = 1, max = 3)
        private List<@NotNull @Valid Reference> references;
    }

    @Data
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Reference {
        @NotBlank
        @Size(max = 20)
        private String evidenceId;

        @NotBlank
        @Size(min = 3, max = 1000)
        private String evidenceQuote;
    }
}
