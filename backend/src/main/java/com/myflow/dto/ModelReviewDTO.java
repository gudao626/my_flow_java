package com.myflow.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import lombok.Data;

import java.util.List;

/** 模型只能填写摘要与问题，不允许填写 SHA、来源和保存状态。 */
@Data
public class ModelReviewDTO {
    @NotBlank
    @Size(max = 3000)
    private String summary;

    @NotNull
    @Size(max = 10)
    private List<@NotNull @Valid FindingDTO> findings;
}
