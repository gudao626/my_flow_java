package com.myflow.controller;

import com.myflow.dto.*;
import com.myflow.service.IWeeklyReportService;
import com.myflow.vo.*;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/weekly-reports")
public class WeeklyReportController {
    private final IWeeklyReportService reports;

    @PostMapping
    public Result<WeeklyReportVO> create(@Valid @RequestBody WeeklyReportRequestDTO request) {
        return Result.ok(reports.create(request));
    }

    @GetMapping
    public Result<PageVO<WeeklyReportVO>> list(
            @RequestParam(defaultValue = "5") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return Result.ok(reports.list(limit, offset));
    }

    @GetMapping("/{id}")
    public Result<WeeklyReportVO> get(@PathVariable UUID id) {
        return Result.ok(reports.get(id));
    }

    @PostMapping("/{id}/publish")
    public Result<WeeklyReportVO> publish(
            @PathVariable UUID id,
            @RequestHeader(value = "X-Action-Approval-Key", required = false) String key) {
        return Result.ok(reports.publish(id, key));
    }
}
