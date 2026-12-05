package com.myflow.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.Data;

/** 只接收用户主动提供的文本，不根据路径读服务器文件，也不下载任意 URL。 */
@Data
public class KnowledgeImportDTO {
    @NotBlank
    @Size(max = 200)
    private String title;

    // 空值代表旧版未归属仓库资料；新项目文档建议填写 GitHub 仓库主页。
    @Size(max = 300)
    @JsonProperty("repo_url")
    private String repoUrl;

    @NotBlank
    @Size(max = 300)
    @JsonProperty("source_ref")
    private String sourceRef;

    @NotBlank
    @Size(max = 60000)
    private String content;
}
