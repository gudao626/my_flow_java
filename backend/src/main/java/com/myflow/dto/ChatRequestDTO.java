package com.myflow.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.Data;

import java.util.UUID;

/** 聊天请求参数，只接收用户输入，不保存数据库信息。 */
@Data
public class ChatRequestDTO {
    @io.swagger.v3.oas.annotations.media.Schema(
            description = "本次用户消息",
            example = "请调用 get_utc_time 查询当前 UTC 时间")
    @NotBlank
    @Size(max = 8000)
    private String message;

    @JsonProperty("session_id")
    private UUID sessionId;
}
