package com.theieltsspells.shared.cache;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PublicReadCacheTests {
    private final Map<String, String> values = new HashMap<>();
    private final PublicReadCacheProperties properties = new PublicReadCacheProperties();
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> operations = mock(ValueOperations.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
    private PublicReadCache cache;

    @BeforeEach
    void setup() {
        properties.setEnabled(true);
        when(provider.getObject()).thenReturn(redis);
        when(redis.opsForValue()).thenReturn(operations);
        doAnswer(call -> values.get(call.getArgument(0))).when(operations).get(anyString());
        when(operations.setIfAbsent(anyString(), anyString())).thenAnswer(call ->
                values.putIfAbsent(call.getArgument(0), call.getArgument(1)) == null);
        doAnswer(call -> { values.put(call.getArgument(0), call.getArgument(1)); return null; })
                .when(operations).set(anyString(), anyString(), any(Duration.class));
        doAnswer(call -> { values.put(call.getArgument(0), call.getArgument(1)); return null; })
                .when(operations).set(anyString(), anyString());
        cache = new PublicReadCache(provider, new ObjectMapper().findAndRegisterModules(), properties);
    }

    private String load(java.util.function.Supplier<String> supplier) {
        return cache.load(PublicReadCache.CMS, "home", new TypeReference<String>() {},
                Duration.ofSeconds(60), supplier, value -> !value.isBlank());
    }

    @Test
    void cachesSuccessfulReadsWithTtlAndInvalidatesByGeneration() {
        var calls = new AtomicInteger();
        assertThat(load(() -> "version-" + calls.incrementAndGet())).isEqualTo("version-1");
        assertThat(load(() -> "version-" + calls.incrementAndGet())).isEqualTo("version-1");
        verify(operations).set(anyString(), eq("\"version-1\""), eq(Duration.ofSeconds(60)));
        cache.invalidateAfterCommit(PublicReadCache.CMS);
        assertThat(load(() -> "version-" + calls.incrementAndGet())).isEqualTo("version-2");
    }

    @Test
    void oldInFlightReadCannotPopulateANewGeneration() {
        assertThat(load(() -> { cache.invalidateAfterCommit(PublicReadCache.CMS); return "old"; })).isEqualTo("old");
        assertThat(load(() -> "new")).isEqualTo("new");
    }

    @Test
    void cacheOutageFallsBackAndRetriesPendingInvalidationBeforeReadingAgain() {
        properties.setRetryDelay(Duration.ZERO);
        load(() -> "old");
        when(operations.get(anyString())).thenThrow(new RedisConnectionFailureException("test"));
        assertThat(load(() -> "database")).isEqualTo("database");
        cache.invalidateAfterCommit(PublicReadCache.CMS);
        doAnswer(call -> values.get(call.getArgument(0))).when(operations).get(anyString());
        assertThat(load(() -> "database-again")).isEqualTo("database-again");
        assertThat(load(() -> "unexpected")).isEqualTo("database-again");
    }

    @Test
    void writeFailuresDoNotFailDatabaseReads() {
        doThrow(new RedisConnectionFailureException("test")).when(operations)
                .set(anyString(), anyString(), any(Duration.class));
        assertThat(load(() -> "database")).isEqualTo("database");
        assertThat(load(() -> "still-database")).isEqualTo("still-database");
    }

    @Test
    void corruptJsonFallsBackWithoutReturningAnInvalidObject() {
        load(() -> "old");
        values.replaceAll((key, value) -> key.endsWith(":generation") ? value : "invalid-json");
        assertThat(load(() -> "fresh-from-database")).isEqualTo("fresh-from-database");
    }

    @Test
    void databaseFailureIsPropagatedWithoutRetryOrCaching() {
        var calls = new AtomicInteger();
        assertThatThrownBy(() -> load(() -> { calls.incrementAndGet(); throw new IllegalStateException("db"); }))
                .isInstanceOf(IllegalStateException.class).hasMessage("db");
        assertThat(calls).hasValue(1);
        verify(operations, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void rollbackDoesNotPublishCacheEntriesOrInvalidations() {
        load(() -> "old");
        String generation = values.get(properties.getNamespace() + ":cms:generation");
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            cache.invalidateAfterCommit(PublicReadCache.CMS);
            cache.load("dictionary", "word", new TypeReference<String>() {}, Duration.ofMinutes(1), () -> "draft", v -> true);
            assertThat(values.get(properties.getNamespace() + ":cms:generation")).isEqualTo(generation);
            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        assertThat(load(() -> "unexpected")).isEqualTo("old");
        assertThat(cache.load("dictionary", "word", new TypeReference<String>() {}, Duration.ofMinutes(1), () -> "committed", v -> true))
                .isEqualTo("committed");
    }

    @Test
    void disabledCacheAndEmptyResultsNeverPopulateRedis() {
        assertThat(load(() -> "")).isEmpty();
        verify(operations, never()).set(anyString(), anyString(), any(Duration.class));
        properties.setEnabled(false);
        clearInvocations(redis);
        assertThat(load(() -> "database")).isEqualTo("database");
        verifyNoInteractions(redis);
    }
}
