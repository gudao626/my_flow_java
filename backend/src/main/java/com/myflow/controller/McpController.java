package com.myflow.controller;

import com.myflow.dto.McpToolCallDTO;
import com.myflow.dto.Result;
import com.myflow.runtime.McpRuntimeService;
import com.myflow.vo.McpCallResultVO;
import com.myflow.vo.McpToolDescriptorVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** MCP HTTP adapter：把本地工具注册表暴露为 tools/list 与 tools/call 两类能力。 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mcp")
public class McpController {
    private final McpRuntimeService runtime;

    @GetMapping("/tools")
    public Result<List<McpToolDescriptorVO>> listTools() {
        return Result.ok(runtime.listTools());
    }

    @PostMapping("/tools/call")
    public Result<McpCallResultVO> call(@Valid @RequestBody McpToolCallDTO request) {
        return Result.ok(runtime.call(request.getName(), request.getArguments(), request.getRepoUrl()));
    }
}
