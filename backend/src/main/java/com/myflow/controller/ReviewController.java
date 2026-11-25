package com.myflow.controller;

import com.myflow.dto.Result;
import com.myflow.dto.ReviewRequestDTO;
import com.myflow.service.IReviewService;
import com.myflow.vo.PageVO;
import com.myflow.vo.ReviewReportVO;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/reviews")
@RequiredArgsConstructor
public class ReviewController {
    private final IReviewService reviewService;

    @PostMapping
    public Result<ReviewReportVO> create(@Valid @RequestBody ReviewRequestDTO request) {
        return Result.ok(reviewService.createReview(request));
    }

    @GetMapping
    public Result<PageVO<ReviewReportVO>> queryPage(
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return Result.ok(reviewService.queryPage(limit, offset));
    }

    @GetMapping("/{id}")
    public Result<ReviewReportVO> getById(@PathVariable UUID id) {
        return Result.ok(reviewService.getReview(id));
    }
}
