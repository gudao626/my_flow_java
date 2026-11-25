package com.myflow.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import lombok.Data;

import java.util.List;

/** 根因只是待验证假设，必须同时提供来源片段 ID 和原文。 */
@Data
public class CiAnalysisDTO {
    @NotBlank
    @Size(max = 3000)
    private String summary;

    @NotNull
    @Size(max = 5)
    private List<@NotNull @Valid Hypothesis> hypotheses;

    @Data
    @com.fasterxml.jackson.databind.annotation.JsonNaming(
            com.fasterxml.jackson.databind.PropertyNamingStrategies.SnakeCaseStrategy.class)
    public static class Hypothesis {
        @NotBlank
        @Size(max = 1000)
        private String cause;

        @NotBlank
        @Size(max = 20)
        private String evidenceId;

        @NotBlank
        @Size(min = 3, max = 1000)
        private String evidenceQuote;

        @NotBlank
        @Size(max = 2000)
        private String suggestion;
    }
}
