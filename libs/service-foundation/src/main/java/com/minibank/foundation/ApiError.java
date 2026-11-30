package com.minibank.foundation;

import java.time.Instant;
import java.util.Map;

public record ApiError(Instant timestamp, int status, String code, String message,
                       String path, String correlationId, Map<String, String> fieldErrors) {
    public static ApiError of(int status, String code, String message, String path,
                              String correlationId, Map<String, String> fields) {
        return new ApiError(Instant.now(), status, code, message, path, correlationId, fields);
    }
}
