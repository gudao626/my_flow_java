package com.myflow.controller;

import com.myflow.dto.*;
import com.myflow.service.IWeeklyReportService;
import com.myflow.service.impl.WeeklyScheduleService;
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
    private final WeeklyScheduleService schedule;

    @GetMapping("/schedule")
    public Result<WeeklyScheduleVO> schedule() {
        return Result.ok(schedule.status());
    }

    @PostMapping("/schedule/trigger")
    public Result<WeeklyScheduleVO> triggerSchedule(
            @RequestHeader(value = "X-Action-Approval-Key", required = false) String key) {
        return Result.ok(schedule.trigger(key));
    }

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
