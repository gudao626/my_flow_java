package com.myflow.controller;

import com.myflow.dto.Result;
import com.myflow.github.RepoCodeCollector;
import com.myflow.vo.RepoCodeVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** 手动浏览与 Agent 工具共用只读采集器；GET 不调用模型，也不保存代码。 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/repo-code")
public class RepoCodeController {
    private final RepoCodeCollector code;

    @GetMapping("/entries")
    public Result<RepoCodeVO> list(
            @RequestParam(name = "repo_url") String repoUrl,
            @RequestParam(defaultValue = "") String path,
            @RequestParam(name = "commit_sha", defaultValue = "") String commitSha) {
        return Result.ok(code.list(repoUrl, path, commitSha));
    }

    @GetMapping("/file")
    public Result<RepoCodeVO> read(
            @RequestParam(name = "repo_url") String repoUrl,
            @RequestParam String path,
            @RequestParam(name = "commit_sha") String commitSha,
            @RequestParam(name = "start_line", defaultValue = "1") int startLine) {
        return Result.ok(code.read(repoUrl, path, commitSha, startLine));
    }
}
