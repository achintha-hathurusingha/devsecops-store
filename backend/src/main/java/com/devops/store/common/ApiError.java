package com.devops.store.common;

import java.time.Instant;
import java.util.Map;

import org.slf4j.MDC;

public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String message,
        String path,
        String correlationId,
        Map<String, String> fieldErrors
) {
    public ApiError(
            Instant timestamp,
            int status,
            String error,
            String message,
            String path,
            Map<String, String> fieldErrors
    ) {
        this(timestamp, status, error, message, path, MDC.get(CorrelationIdFilter.MDC_KEY), fieldErrors);
    }

    public static ApiError of(int status, String error, String message, String path) {
        return new ApiError(
                Instant.now(),
                status,
                error,
                message,
                path,
                MDC.get(CorrelationIdFilter.MDC_KEY),
                Map.of()
        );
    }
}
