package com.myflow.exception;

import lombok.Getter;

/** 只保存可以公开的业务错误，不能把密钥或完整上游响应放入 message。 */
@Getter
public class BusinessException extends RuntimeException {
    /** 仅标记后端已识别的失败来源；工作流据此生成安全提示，不复制异常正文。 */
    public enum Kind {
        UNCLASSIFIED,
        GITHUB_EVIDENCE_UNAVAILABLE,
        GITHUB_ACCESS_DENIED,
        PR_VERSION_CHANGED,
        MODEL_OUTPUT_INVALID,
        MODEL_UPSTREAM_UNAVAILABLE,
        MODEL_CONFIGURATION_INVALID
    }

    private final int status;
    private final Kind kind;

    public BusinessException(int status, String message) {
        this(status, Kind.UNCLASSIFIED, message);
    }

    public BusinessException(int status, Kind kind, String message) {
        super(message);
        this.status = status;
        this.kind = kind;
    }
}
