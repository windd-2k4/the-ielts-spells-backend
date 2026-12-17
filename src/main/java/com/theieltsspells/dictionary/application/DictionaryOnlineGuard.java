package com.theieltsspells.dictionary.application;

import com.theieltsspells.dictionary.infrastructure.DictionaryProperties;
import com.theieltsspells.shared.application.CodedApiException;
import org.springframework.http.HttpStatus;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/** Process-local admission bound for public network fallbacks, not Hybrid or provider quota accounting. */
final class DictionaryOnlineGuard {
    private final LongSupplier nanoTime;
    private long windowStart;
    private int admitted;
    private int active;

    DictionaryOnlineGuard() { this(System::nanoTime); }
    DictionaryOnlineGuard(LongSupplier nanoTime) { this.nanoTime = nanoTime; this.windowStart = nanoTime.getAsLong(); }

    synchronized Permit acquire(DictionaryProperties properties) {
        if (!properties.isPublicOnlineEnabled()) {
            throw new CodedApiException(HttpStatus.SERVICE_UNAVAILABLE, "DICTIONARY_ONLINE_DISABLED", "Tra cứu trực tuyến đang tạm tắt.");
        }
        long now = nanoTime.getAsLong();
        if (now - windowStart >= Duration.ofMinutes(1).toNanos()) { windowStart = now; admitted = 0; }
        if (admitted >= Math.clamp(properties.getPublicOnlineRequestsPerMinute(), 1, 1200)
                || active >= Math.clamp(properties.getPublicOnlineConcurrentRequests(), 1, 4)) {
            throw new CodedApiException(HttpStatus.TOO_MANY_REQUESTS, "DICTIONARY_ONLINE_LIMIT", "Tra cứu trực tuyến đang bận. Vui lòng thử lại sau.");
        }
        admitted++;
        active++;
        return new Permit();
    }

    final class Permit implements AutoCloseable {
        private final AtomicBoolean closed = new AtomicBoolean();
        @Override public void close() {
            if (closed.compareAndSet(false, true)) synchronized (DictionaryOnlineGuard.this) { active--; }
        }
    }
}
