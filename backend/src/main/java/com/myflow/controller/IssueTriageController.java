package com.myflow.controller;

import com.myflow.dto.IssueTriageDTO;
import com.myflow.dto.Result;
import com.myflow.service.IIssueTriageService;
import com.myflow.vo.IssueTriageVO;
import com.myflow.vo.PageVO;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/issues/triages")
@RequiredArgsConstructor
public class IssueTriageController {
    private final IIssueTriageService issueTriageService;

    @PostMapping
    public Result<IssueTriageVO> triage(@Valid @RequestBody IssueTriageDTO request) {
        return Result.ok(issueTriageService.triage(request));
    }

    // 历史和详情只读数据库，不触发模型或 GitHub 请求。
    @GetMapping
    public Result<PageVO<IssueTriageVO>> queryPage(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(name = "issue_url", required = false) String issueUrl) {
        return Result.ok(issueTriageService.queryPage(limit, offset, issueUrl));
    }

    @GetMapping("/{id}")
    public Result<IssueTriageVO> getById(@PathVariable UUID id) {
        return Result.ok(issueTriageService.getTriage(id));
    }
}
