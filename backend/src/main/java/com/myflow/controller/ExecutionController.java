package com.myflow.controller;

import com.myflow.dto.Result;
import com.myflow.service.IExecutionService;
import com.myflow.vo.ExecutionVO;
import com.myflow.vo.PageVO;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/executions")
@RequiredArgsConstructor
public class ExecutionController {
    private final IExecutionService executionService;

    @GetMapping
    public Result<PageVO<ExecutionVO>> queryPage(
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset,
            @RequestParam(name = "finish_reason", required = false) String finishReason) {
        return Result.ok(executionService.queryPage(limit, offset, finishReason));
    }

    @GetMapping("/{id}")
    public Result<ExecutionVO> getById(@PathVariable UUID id) {
        return Result.ok(executionService.getExecution(id));
    }
}
