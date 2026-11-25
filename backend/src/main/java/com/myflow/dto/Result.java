package com.myflow.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

/** 统一响应：业务数据放在 data；HTTP 状态码继续表达请求是否成功。 */
@Data
@AllArgsConstructor
public class Result<T> {
    private Boolean success;
    private String errorMsg;
    private T data;
    private Long total;

    public static <T> Result<T> ok(T data) {
        return new Result<>(true, null, data, null);
    }

    public static <T> Result<T> fail(String message) {
        return new Result<>(false, message, null, null);
    }
}
