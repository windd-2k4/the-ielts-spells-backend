package com.theieltsspells.shared.ai;

public class AiProviderException extends RuntimeException {

    public enum Kind {
        TRANSIENT,
        MODEL_UNAVAILABLE,
        PROVIDER_CONFIGURATION,
        INVALID_REQUEST,
        INVALID_RESPONSE
    }

    private final Kind kind;
    private java.time.Duration retryAfter;
    private Integer httpStatus;

    public java.time.Duration retryAfter() { return retryAfter; }
    public Integer httpStatus() { return httpStatus; }
    public AiProviderException metadata(Integer status, java.time.Duration delay) {
        httpStatus=status; retryAfter=delay; return this;
    }

    public AiProviderException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public AiProviderException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
