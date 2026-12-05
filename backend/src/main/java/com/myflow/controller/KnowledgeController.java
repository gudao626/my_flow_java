package com.myflow.controller;

import com.myflow.dto.*;
import com.myflow.service.IKnowledgeService;
import com.myflow.vo.*;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/knowledge")
@RequiredArgsConstructor
public class KnowledgeController {
    private final IKnowledgeService knowledgeService;

    @PostMapping("/documents")
    public Result<KnowledgeDocumentVO> importDocument(
            @Valid @RequestBody KnowledgeImportDTO request) {
        return Result.ok(knowledgeService.importDocument(request));
    }

    @GetMapping("/documents")
    public Result<PageVO<KnowledgeDocumentVO>> queryPage(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return Result.ok(knowledgeService.queryPage(limit, offset));
    }

    @GetMapping("/documents/{id}")
    public Result<KnowledgeDocumentVO> getById(@PathVariable UUID id) {
        return Result.ok(knowledgeService.getDocument(id));
    }

    /** 切换本地检索版本，不查询 GitHub、不调用模型、不删除历史。 */
    @PostMapping("/documents/{id}/activate")
    public Result<KnowledgeDocumentVO> activate(@PathVariable UUID id) {
        return Result.ok(knowledgeService.activateVersion(id));
    }

    @GetMapping("/search")
    public Result<KnowledgeSearchVO> search(
            @RequestParam(defaultValue = "") String q,
            @RequestParam(name = "repo_url", required = false) String repoUrl,
            @RequestParam(defaultValue = "5") int limit) {
        return Result.ok(knowledgeService.search(q, limit, repoUrl));
    }
}
