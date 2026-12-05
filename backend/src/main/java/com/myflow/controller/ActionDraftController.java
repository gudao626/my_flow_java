package com.myflow.controller;

import com.myflow.dto.ActionDraftRequestDTO;
import com.myflow.dto.Result;
import com.myflow.service.IActionDraftService;
import com.myflow.vo.ActionDraftVO;
import com.myflow.vo.PageVO;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/action-drafts")
public class ActionDraftController {
    private final IActionDraftService service;

    @PostMapping
    public Result<ActionDraftVO> create(@Valid @RequestBody ActionDraftRequestDTO request) {
        return Result.ok(service.create(request.getIssueUrl(), request.getBody()));
    }

    @GetMapping
    public Result<PageVO<ActionDraftVO>> list(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return Result.ok(service.list(limit, offset));
    }

    @GetMapping("/{id}")
    public Result<ActionDraftVO> get(@PathVariable String id) {
        return Result.ok(service.get(id));
    }

    @PostMapping("/{id}/confirm")
    public Result<ActionDraftVO> confirm(
            @PathVariable String id,
            @RequestHeader(value = "X-Action-Approval-Key", required = false) String approvalKey) {
        return Result.ok(service.confirm(id, approvalKey));
    }

    @PostMapping("/{id}/cancel")
    public Result<ActionDraftVO> cancel(@PathVariable String id) {
        return Result.ok(service.cancel(id));
    }
}
