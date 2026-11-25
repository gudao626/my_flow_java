package com.myflow.exception;

import com.myflow.dto.Result;

import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<Void>> handleBusinessException(BusinessException exception) {
        return ResponseEntity.status(exception.getStatus())
                .body(Result.fail(exception.getMessage()));
    }

    @ExceptionHandler({
        MethodArgumentNotValidException.class, HandlerMethodValidationException.class,
        MethodArgumentTypeMismatchException.class, HttpMessageNotReadableException.class
    })
    public ResponseEntity<Result<Void>> handleInvalidRequest(Exception exception) {
        return ResponseEntity.unprocessableEntity().body(Result.fail("请求参数无效，请检查必填字段、UUID 和分页范围。"));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Result<Void>> handleDatabaseException(DataAccessException exception) {
        log.warn("Database access failed type={}", exception.getClass().getSimpleName());
        return ResponseEntity.status(503).body(Result.fail("历史记录暂不可用，请稍后重试。"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleUnexpectedException(Exception exception) {
        // 不打印可能包含用户正文或上游密钥的异常 message。
        log.error("Unexpected request failure type={}", exception.getClass().getSimpleName());
        return ResponseEntity.internalServerError().body(Result.fail("服务内部异常，请查看服务端日志。"));
    }
}
