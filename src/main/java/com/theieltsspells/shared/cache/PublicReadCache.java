package com.theieltsspells.shared.cache;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Optional cache for public read models only. Database errors are never swallowed here. */
@Slf4j
@Component
public class PublicReadCache {
    public static final String CMS = "cms";
    public static final String DICTIONARY = "dictionary";
    private final ObjectProvider<StringRedisTemplate> templates;
    private final ObjectMapper mapper;
    private final PublicReadCacheProperties properties;
    private final ConcurrentHashMap<String, String> pendingInvalidations = new ConcurrentHashMap<>();
    private volatile long retryAt;

    public PublicReadCache(@Qualifier("publicReadRedisTemplate") ObjectProvider<StringRedisTemplate> templates,
                           ObjectMapper mapper, PublicReadCacheProperties properties) {
        this.templates = templates;
        this.mapper = mapper;
        this.properties = properties;
    }

    public <T> T load(String region, String key, TypeReference<T> type, Duration ttl,
                      Supplier<T> database, Predicate<T> cacheable) {
        if (!available() || ttl.isZero() || ttl.isNegative()) return database.get();
        StringRedisTemplate redis;
        String dataKey;
        try {
            redis = templates.getObject();
            flushInvalidation(redis, region);
            String generation = redis.opsForValue().get(generationKey(region));
            if (generation == null) {
                redis.opsForValue().setIfAbsent(generationKey(region), UUID.randomUUID().toString());
                generation = redis.opsForValue().get(generationKey(region));
                if (generation == null) throw new IllegalStateException("Cache generation unavailable");
            }
            // Capture the generation BEFORE loading PostgreSQL: an in-flight old read cannot
            // repopulate the active generation after a concurrent committed mutation.
            dataKey = generationKey(region) + ":" + generation + ":" + digest(key);
            String json = redis.opsForValue().get(dataKey);
            if (json != null) {
                T cached = mapper.readValue(json, type);
                if (cached != null && cacheable.test(cached)) return cached;
                throw new IllegalStateException("Invalid public cache value");
            }
        } catch (Exception failure) {
            unavailable();
            return database.get();
        }
        T value = database.get();
        if (value != null && cacheable.test(value)) {
            afterCommit(() -> {
                if (!available()) return;
                try { redis.opsForValue().set(dataKey, mapper.writeValueAsString(value), ttl); }
                catch (Exception failure) { unavailable(); }
            });
        }
        return value;
    }

    /** Rotate a region after commit, making all old entries unreachable until their TTL expires. */
    public void invalidateAfterCommit(String region) {
        if (!properties.isEnabled()) return;
        afterCommit(() -> {
            pendingInvalidations.put(region, UUID.randomUUID().toString());
            if (!available()) return;
            try { flushInvalidation(templates.getObject(), region); }
            catch (Exception failure) { unavailable(); }
        });
    }

    private synchronized void flushInvalidation(StringRedisTemplate redis, String region) {
        String generation = pendingInvalidations.get(region);
        if (generation == null) return;
        redis.opsForValue().set(generationKey(region), generation);
        pendingInvalidations.remove(region, generation);
    }

    private String generationKey(String region) {
        return properties.getNamespace() + ":" + region + ":generation";
    }

    private boolean available() {
        return properties.isEnabled() && System.nanoTime() >= retryAt;
    }

    private void unavailable() {
        retryAt = System.nanoTime() + properties.getRetryDelay().toNanos();
        // Never log connection details, credentials, content or lookup terms.
        log.debug("Public read cache unavailable; using PostgreSQL until the next retry window");
    }

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { action.run(); }
            });
        } else action.run();
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
