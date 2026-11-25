package com.myflow.exception;

import lombok.Getter;

/** 只保存可以公开的业务错误，不能把密钥或完整上游响应放入 message。 */
@Getter
public class BusinessException extends RuntimeException {
    private final int status;

    public BusinessException(int status, String message) {
        super(message);
        this.status = status;
    }
}
