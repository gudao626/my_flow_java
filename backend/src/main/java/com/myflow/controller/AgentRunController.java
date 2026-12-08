package com.myflow.controller;

import com.myflow.dto.ChatRequestDTO;
import com.myflow.dto.Result;
import com.myflow.dto.WorkflowRequestDTO;
import com.myflow.service.IChatService;
import com.myflow.service.IWorkflowService;
import com.myflow.service.TraceService;
import com.myflow.vo.AgentRunStartVO;
import com.myflow.vo.AgentRunVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;

/**
 * 运行观测接口：先返回 AgentRun 编号，再通过 SSE 订阅实时事件。
 * 原有 /api/chat、/api/workflows 同步接口不变，这组接口用于工作台的实时体验。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/agent-runs")
public class AgentRunController {
    private final IChatService chatService;
    private final IWorkflowService workflowService;
    private final TraceService traceService;

    @PostMapping("/chat")
    public Result<AgentRunStartVO> startChat(@Valid @RequestBody ChatRequestDTO request) {
        return Result.ok(chatService.startAsync(request));
    }

    @PostMapping("/workflow")
    public Result<AgentRunStartVO> startWorkflow(@Valid @RequestBody WorkflowRequestDTO request) {
        return Result.ok(workflowService.startAsync(request));
    }

    @GetMapping("/{id}")
    public Result<AgentRunVO> detail(@PathVariable UUID id) {
        return Result.ok(traceService.detail(id));
    }

    @GetMapping(value = "/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(
            @PathVariable UUID id,
            @RequestParam(name = "after_seq", defaultValue = "0") long afterSeq,
            @RequestHeader(name = "Last-Event-ID", required = false) String lastEventId) {
        // 浏览器 EventSource 重连会自动携带 Last-Event-ID；显式参数便于调试和下载回放。
        long cursor = Math.max(0L, afterSeq);
        if (lastEventId != null) {
            try {
                cursor = Math.max(cursor, Long.parseLong(lastEventId));
            } catch (NumberFormatException ignored) {
                // 非数字的客户端游标不应阻断订阅，继续使用 after_seq。
            }
        }
        return traceService.subscribe(id, cursor);
    }
}
