package com.myflow.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.Data;

/** 分诊只需 Issue 地址；不接受用户直接填写 GitHub 的标签、负责人或状态。 */
@Data
public class IssueTriageDTO {
    @NotBlank
    @Size(max = 1000)
    @JsonProperty("issue_url")
    private String issueUrl;
}
