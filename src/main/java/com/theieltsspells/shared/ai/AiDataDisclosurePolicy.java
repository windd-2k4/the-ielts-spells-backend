package com.theieltsspells.shared.ai;

import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/** Reject rather than rewrite assessed evidence or silently transmit obvious contact/credential data. */
public final class AiDataDisclosurePolicy {
    private static final Pattern SENSITIVE=Pattern.compile(
            "(?i)(?:[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}|\\bBearer\\s+\\S+|\\bsk-[a-z0-9_-]{8,}|\\bAIza[a-z0-9_-]{16,}|\\b(?:api[_ -]?key|password|secret|account[_ -]?number)\\s*[:=]\\s*\\S+|\\b(?:\\+?84|0)[ .-]?(?:\\d[ .-]?){9,10}\\b)"
    );
    public static void requireSafe(String system,String user) {
        if(SENSITIVE.matcher(system+"\n"+user).find())throw new com.theieltsspells.shared.application.CodedApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                "SENSITIVE_DATA_DETECTED","Hãy bỏ thông tin liên hệ, tài khoản và khóa bí mật trước khi gửi đến AI.");
    }
    private AiDataDisclosurePolicy() { }
}
