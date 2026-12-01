package com.myflow.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.*;

import lombok.Data;

@Data
public class WorkflowRequestDTO {
    @NotBlank
    @Size(max = 1000)
    @JsonProperty("pr_url")
    private String prUrl;

    @NotBlank
    @Size(max = 1000)
    @JsonProperty("job_url")
    private String jobUrl;

    // 用户可以指定相关 Issue；不填写时保持原有 PR × CI 工作流。
    @Size(max = 1000)
    @JsonProperty("issue_url")
    private String issueUrl;
}
