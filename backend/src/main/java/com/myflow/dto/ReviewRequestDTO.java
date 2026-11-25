package com.myflow.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.Data;

/** PR 审查请求，Java 使用驼峰名，对外兼容 pr_url。 */
@Data
public class ReviewRequestDTO {
    @io.swagger.v3.oas.annotations.media.Schema(
            description = "GitHub PR 完整链接",
            example = "https://github.com/gudao626/my_flow/pull/2")
    @NotBlank
    @Size(max = 1000)
    @JsonProperty("pr_url")
    private String prUrl;
}
