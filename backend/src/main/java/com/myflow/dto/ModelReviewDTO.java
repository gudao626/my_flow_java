package com.myflow.dto;

import com.myflow.vo.ReviewReportVO.Finding;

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
    // 只共用问题条目，不接受模型填写完整 ReviewReportVO。
    private List<@NotNull @Valid Finding> findings;
}
