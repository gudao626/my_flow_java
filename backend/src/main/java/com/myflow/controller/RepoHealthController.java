package com.myflow.controller;

import com.myflow.dto.RepoHealthRequestDTO;
import com.myflow.dto.Result;
import com.myflow.service.IRepoHealthService;
import com.myflow.vo.PageVO;
import com.myflow.vo.RepoHealthVO;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/repo-health")
public class RepoHealthController {
    private final IRepoHealthService service;

    @PostMapping
    public Result<RepoHealthVO> create(@Valid @RequestBody RepoHealthRequestDTO request) {
        return Result.ok(service.create(request.getRepoUrl()));
    }

    @GetMapping
    public Result<PageVO<RepoHealthVO>> list(
            @RequestParam(defaultValue = "5") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return Result.ok(service.list(limit, offset));
    }

    @GetMapping("/{id}")
    public Result<RepoHealthVO> get(@PathVariable UUID id) {
        return Result.ok(service.get(id));
    }
}
