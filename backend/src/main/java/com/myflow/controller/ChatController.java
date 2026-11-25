package com.myflow.controller;

import com.myflow.dto.ChatRequestDTO;
import com.myflow.dto.Result;
import com.myflow.service.IChatService;
import com.myflow.vo.ChatResponseVO;
import com.myflow.vo.SessionVO;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Controller 只接收参数、调用业务接口、包装响应，不执行 Agent 或 SQL。 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ChatController {
    private final IChatService chatService;

    @PostMapping("/chat")
    public Result<ChatResponseVO> chat(@Valid @RequestBody ChatRequestDTO request) {
        return Result.ok(chatService.chat(request));
    }

    @PostMapping("/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    public Result<SessionVO> createSession() {
        return Result.ok(chatService.createSession());
    }
}
