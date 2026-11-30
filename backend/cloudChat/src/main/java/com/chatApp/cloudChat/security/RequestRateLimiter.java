package com.chatApp.cloudChat.security;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.chatApp.cloudChat.exception.RateLimitExceededException;

/**
 * Shared in-memory fixed-window rate limiter for REST and WebSocket endpoints.
 *
 * // shortcut: in-memory single-node counters; move to Redis or an API gateway when running multiple instances
 */
@Component
public class RequestRateLimiter {

    public static final Duration DEFAULT_WINDOW = Duration.ofMinutes(1);
    static final int MAX_BUCKETS = 20_000;

    private final ConcurrentHashMap<String, Window> buckets = new ConcurrentHashMap<>();
    private final Clock clock;

    /**
     * Creates the Spring-managed limiter backed by the UTC system clock.
     */
    @Autowired
    public RequestRateLimiter() {
        this(Clock.systemUTC());
    }

    /**
     * Creates a limiter with an injectable clock so tests can control window boundaries deterministically.
     */
    RequestRateLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Enforces {@code limit} requests per default 1-minute window for {@code key}.
     * Delegates to {@link #check(String, int, Duration)} with {@link #DEFAULT_WINDOW}.
     */
    public void check(String key, int limit) {
        check(key, limit, DEFAULT_WINDOW);
    }

    /**
     * Atomically records one request for {@code key} inside a fixed window of {@code window}.
     * Resets expired windows in place, evicts expired entries when the map reaches capacity,
     * fails closed if the map is still saturated (OOM DDoS guard), and throws {@link RateLimitExceededException}
     * once the count exceeds {@code limit}.
     */
    public void check(String key, int limit, Duration window) {
        long nowMs = clock.millis();
        long windowMs = Math.max(1_000L, window.toMillis());
        String normalizedKey = normalizeKey(key);

        if (buckets.size() >= MAX_BUCKETS && !buckets.containsKey(normalizedKey)) {
            buckets.entrySet().removeIf(entry -> nowMs - entry.getValue().windowStartMs >= entry.getValue().windowMs);
            if (buckets.size() >= MAX_BUCKETS) {
                throw new RateLimitExceededException("Too many requests. Please try again later.", 1);
            }
        }

        Window current = buckets.compute(normalizedKey, (k, existing) -> {
            if (existing == null || nowMs - existing.windowStartMs >= existing.windowMs) {
                return new Window(nowMs, windowMs, 1);
            }
            return new Window(existing.windowStartMs, existing.windowMs, existing.count + 1);
        });

        if (current.count > limit) {
            long remainingMs = Math.max(1L, current.windowMs - (nowMs - current.windowStartMs));
            long retryAfterSeconds = (remainingMs + 999L) / 1000L;
            throw new RateLimitExceededException(
                    "Too many requests. Please try again later.", retryAfterSeconds);
        }
    }

    /**
     * Normalizes a bucket key to trimmed lowercase so whitespace or casing variations cannot bypass limits.
     */
    private static String normalizeKey(String raw) {
        return raw == null || raw.isBlank() ? "unknown" : raw.trim().toLowerCase(Locale.ROOT);
    }

    private record Window(long windowStartMs, long windowMs, int count) {
    }
}
