package com.theieltsspells.shared.ai;

import jakarta.validation.constraints.*;

public record AiOperatingPolicy(
        @Min(1) @Max(600) Integer requestTimeoutSeconds,
        @Min(1) @Max(3600) int totalBudgetSeconds,
        @Min(0) @Max(3) int maxRetries,
        @Min(0) @Max(30000) int initialBackoffMs,
        @Min(0) @Max(60000) int maxBackoffMs,
        boolean fallbackTransient, boolean fallbackUnavailable,
        boolean fallbackAuth, boolean fallbackInvalidResponse) {
    public boolean permits(AiProviderException.Kind kind) {
        return switch(kind) {
            case TRANSIENT -> fallbackTransient;
            case MODEL_UNAVAILABLE -> fallbackUnavailable;
            case PROVIDER_CONFIGURATION -> fallbackAuth;
            case INVALID_RESPONSE -> fallbackInvalidResponse;
            case INVALID_REQUEST -> false;
        };
    }
}
