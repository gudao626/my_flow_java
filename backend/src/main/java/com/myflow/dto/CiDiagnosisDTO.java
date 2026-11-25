package com.myflow.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.Data;

/** 输入具体的 Job 地址，不把 Run 地址误认为只有一个任务。 */
@Data
public class CiDiagnosisDTO {
    @NotBlank
    @Size(max = 1000)
    @JsonProperty("job_url")
    private String jobUrl;
}
