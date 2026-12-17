package com.theieltsspells.dictionary.application;

import com.theieltsspells.dictionary.infrastructure.DictionaryProperties;
import com.theieltsspells.shared.application.CodedApiException;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.*;

class DictionaryOnlineGuardTests {
    @Test void publicNetworkCapacityIsBoundedAndAClosedPermitCannotReleaseAnotherRequest() {
        var properties = new DictionaryProperties();
        var guard = new DictionaryOnlineGuard();
        var first = guard.acquire(properties); var second = guard.acquire(properties);
        assertThatThrownBy(() -> guard.acquire(properties)).isInstanceOf(CodedApiException.class)
                .extracting(e -> ((CodedApiException)e).status().value()).isEqualTo(429);
        first.close(); first.close();
        var replacement = guard.acquire(properties);
        assertThatThrownBy(() -> guard.acquire(properties)).isInstanceOf(CodedApiException.class);
        replacement.close(); second.close();
        try (var ignored = guard.acquire(properties)) { /* Capacity was released. */ }
    }

    @Test void failedWorkStillConsumesAdmissionAndWindowResetDoesNotReleaseActiveRequests() {
        var time = new AtomicLong(); var guard = new DictionaryOnlineGuard(time::get);
        var properties = new DictionaryProperties(); properties.setPublicOnlineRequestsPerMinute(2);
        var first = guard.acquire(properties); var second = guard.acquire(properties);
        first.close();
        assertThatThrownBy(() -> guard.acquire(properties)).isInstanceOf(CodedApiException.class);
        time.addAndGet(Duration.ofMinutes(1).toNanos());
        var nextWindow = guard.acquire(properties);
        assertThatThrownBy(() -> guard.acquire(properties)).isInstanceOf(CodedApiException.class);
        nextWindow.close(); second.close();
    }

    @Test void disabledOnlineModeDoesNotConsumeAdmission() {
        var properties = new DictionaryProperties(); properties.setPublicOnlineEnabled(false);
        properties.setPublicOnlineRequestsPerMinute(1); var guard = new DictionaryOnlineGuard();
        assertThatThrownBy(() -> guard.acquire(properties)).isInstanceOf(CodedApiException.class)
                .extracting(e -> ((CodedApiException)e).code()).isEqualTo("DICTIONARY_ONLINE_DISABLED");
        properties.setPublicOnlineEnabled(true);
        try (var ignored = guard.acquire(properties)) { /* The denied call did not spend admission. */ }
    }
}
