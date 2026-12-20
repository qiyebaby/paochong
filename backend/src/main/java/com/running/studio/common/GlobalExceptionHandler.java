package com.running.studio.common;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.AuthenticationException;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    @ExceptionHandler({MethodArgumentNotValidException.class, ConstraintViolationException.class, HandlerMethodValidationException.class, MethodArgumentTypeMismatchException.class, HttpMessageNotReadableException.class, IllegalArgumentException.class})
    public ResponseEntity<ApiResponse<Void>> validation(Exception exception) {
        String message = "请求参数不合法，请检查取值范围";
        if (exception instanceof MethodArgumentNotValidException invalid && invalid.getBindingResult().hasErrors()) {
            var error = invalid.getBindingResult().getFieldErrors().stream().findFirst()
                    .orElse(null);
            if (error != null && error.getDefaultMessage() != null && !error.getDefaultMessage().isBlank())
                message = error.getDefaultMessage();
        } else if (exception instanceof IllegalArgumentException && exception.getMessage() != null
                && !exception.getMessage().isBlank()) {
            message = exception.getMessage();
        }
        return ResponseEntity.badRequest().body(ApiResponse.error(400, message));
    }
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiResponse<Void>> domain(ApiException exception) { return ResponseEntity.status(exception.getStatus()).body(ApiResponse.error(exception.getStatus(), exception.getMessage())); }
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> authentication(AuthenticationException exception) { return ResponseEntity.status(401).body(ApiResponse.error(401, "账号或密码不正确")); }
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Void>> conflict(DataIntegrityViolationException exception) { return ResponseEntity.status(409).body(ApiResponse.error(409, "记录发生冲突，请刷新后重试")); }
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> unexpected(Exception exception) {
        LOG.error("Request failed", exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, "服务暂时不可用，请稍后重试"));
    }
}
