package com.running.studio.common;

import java.time.Instant;
import org.slf4j.MDC;

public record ApiResponse<T>(int code, String message, T data, String traceId, Instant timestamp) {
    public static <T> ApiResponse<T> success(T data) { return new ApiResponse<>(0, "OK", data, MDC.get("traceId"), Instant.now()); }
    public static ApiResponse<Void> error(int code, String message) { return new ApiResponse<>(code, message, null, MDC.get("traceId"), Instant.now()); }
}
