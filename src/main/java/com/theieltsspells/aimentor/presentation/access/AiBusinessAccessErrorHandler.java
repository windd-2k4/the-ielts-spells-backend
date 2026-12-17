package com.theieltsspells.aimentor.presentation.access;

import com.theieltsspells.aimentor.application.access.AiAccessException;
import com.theieltsspells.shared.web.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import java.time.Instant;

/** Handles only the AI access exception; unrelated owner-service error contracts remain intact. */
@Order(-1)
@RestControllerAdvice
public class AiBusinessAccessErrorHandler {
    @ExceptionHandler(AiAccessException.class)
    public ResponseEntity<ApiError> denied(AiAccessException error,HttpServletRequest request) {
        var response=ResponseEntity.status(error.status()).header("Cache-Control","no-store");
        if(error.status().value()==429)response.header("Retry-After",error.retryAfterSeconds()==null?"60":error.retryAfterSeconds().toString());
        return response.body(new ApiError(error.code(),error.getMessage(),request.getRequestURI(),Instant.now()));
    }
}
