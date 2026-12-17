package com.theieltsspells.aimentor.application.access;

import com.theieltsspells.shared.application.CodedApiException;
import org.springframework.http.HttpStatus;

public class AiAccessException extends CodedApiException {
    private Integer retryAfterSeconds;
    public AiAccessException(HttpStatus status, String code, String message) { super(status, code, message); }
    public Integer retryAfterSeconds() { return retryAfterSeconds; }
    public AiAccessException withRetryAfterSeconds(Integer value) { retryAfterSeconds=value;return this; }
    public static AiAccessException denied() {
        return new AiAccessException(HttpStatus.FORBIDDEN,"ACCESS_DENIED","Kết nối AI cá nhân chưa được phép cho yêu cầu này.");
    }
}
