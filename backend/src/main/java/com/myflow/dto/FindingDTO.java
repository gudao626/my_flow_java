package com.myflow.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import lombok.Data;

/** 模型提出的问题，反序列化后还需检查字段约束和代码引用。 */
@Data
public class FindingDTO {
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
