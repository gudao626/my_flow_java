package com.myflow.controller;

import com.myflow.dto.ProjectMemoryRequestDTO;
import com.myflow.dto.Result;
import com.myflow.service.IProjectMemoryService;
import com.myflow.vo.PageVO;
import com.myflow.vo.ProjectMemoryVO;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/project-memories")
public class ProjectMemoryController {
    private final IProjectMemoryService service;

    @PostMapping
    public Result<ProjectMemoryVO> propose(@Valid @RequestBody ProjectMemoryRequestDTO request) {
        return Result.ok(
                service.propose(
                        request.getRepoUrl(), request.getContent(), request.getSourceRef()));
    }

    @GetMapping
    public Result<PageVO<ProjectMemoryVO>> list(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return Result.ok(service.list(limit, offset));
    }

    @GetMapping("/search")
    public Result<ProjectMemoryVO.Search> search(
            @RequestParam("repo_url") String repoUrl,
            @RequestParam String q,
            @RequestParam(defaultValue = "5") int limit) {
        return Result.ok(service.search(repoUrl, q, limit));
    }

    @GetMapping("/{id}")
    public Result<ProjectMemoryVO> get(@PathVariable String id) {
        return Result.ok(service.get(id));
    }

    @PostMapping("/{id}/approve")
    public Result<ProjectMemoryVO> approve(
            @PathVariable String id,
            @RequestHeader(value = "X-Action-Approval-Key", required = false) String key) {
        return Result.ok(service.approve(id, key));
    }

    @PostMapping("/{id}/revoke")
    public Result<ProjectMemoryVO> revoke(
            @PathVariable String id,
            @RequestHeader(value = "X-Action-Approval-Key", required = false) String key) {
        return Result.ok(service.revoke(id, key));
    }
}
