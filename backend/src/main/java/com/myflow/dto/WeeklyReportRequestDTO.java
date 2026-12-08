package com.myflow.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.Data;

@Data
public class WeeklyReportRequestDTO {
    @NotBlank
    @Size(max = 300)
    @JsonProperty("repo_url")
    private String repoUrl;

    @NotBlank
    @Size(max = 10)
    @JsonProperty("week_start")
    private String weekStart;
}
