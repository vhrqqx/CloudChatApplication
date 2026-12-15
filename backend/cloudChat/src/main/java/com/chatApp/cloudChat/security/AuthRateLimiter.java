package com.chatApp.cloudChat.security;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.chatApp.cloudChat.exception.RateLimitExceededException;

/**
 * In-memory fixed-window rate limiter for authentication endpoints.
 *
 * // shortcut: in-memory single-node counters; move to Redis when running multiple backend instances
 */
@Component
public class AuthRateLimiter {

    static final Duration WINDOW = Duration.ofMinutes(1);
    static final int REGISTER_LIMIT_PER_IP = 15;
    static final int LOGIN_LIMIT_PER_IP = 40;
    static final int LOGIN_LIMIT_PER_EMAIL = 10;
    private static final int MAX_BUCKETS = 10_000;

    private final ConcurrentHashMap<String, Window> buckets = new ConcurrentHashMap<>();
    private final Clock clock;

    /**
     * Creates the Spring-managed rate limiter backed by the UTC system clock.
     */
    @Autowired
    public AuthRateLimiter() {
        this(Clock.systemUTC());
    }

    /**
     * Creates a rate limiter using a custom clock so tests can advance time deterministically.
     */
    AuthRateLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * Enforces the per-IP rate limit on registration requests.
     * Increments the IP's current window counter and throws {@link RateLimitExceededException} when exceeded.
     */
    public void checkRegister(String clientIp) {
        consume("register:ip:" + normalizeKey(clientIp), REGISTER_LIMIT_PER_IP);
    }

    /**
     * Enforces both per-IP and per-email rate limits on login requests.
     * Checks IP first to stop credential stuffing, then email to stop distributed brute-force on one account.
     */
    public void checkLogin(String clientIp, String email) {
        consume("login:ip:" + normalizeKey(clientIp), LOGIN_LIMIT_PER_IP);
        consume("login:email:" + normalizeKey(email), LOGIN_LIMIT_PER_EMAIL);
    }

    /**
     * Atomically records one attempt for {@code key} inside its fixed time window.
     * Resets expired windows in place, prunes stale entries if the map grows too large, and throws on overflow.
     */
    private void consume(String key, int limit) {
        long nowMs = clock.millis();
        long windowMs = WINDOW.toMillis();

        if (buckets.size() >= MAX_BUCKETS) {
            buckets.entrySet().removeIf(entry -> nowMs - entry.getValue().windowStartMs >= windowMs);
        }

        Window current = buckets.compute(key, (k, existing) -> {
            if (existing == null || nowMs - existing.windowStartMs >= windowMs) {
                return new Window(nowMs, 1);
            }
            return new Window(existing.windowStartMs, existing.count + 1);
        });

        if (current.count > limit) {
            long remainingMs = Math.max(1L, windowMs - (nowMs - current.windowStartMs));
            long retryAfterSeconds = (remainingMs + 999L) / 1000L;
            throw new RateLimitExceededException(
                    "Too many requests. Please try again later.", retryAfterSeconds);
        }
    }

    /**
     * Normalizes a raw IP or email into a trimmed lowercase key so casing/whitespace cannot bypass limits.
     */
    private static String normalizeKey(String raw) {
        return raw == null || raw.isBlank() ? "unknown" : raw.trim().toLowerCase(Locale.ROOT);
    }

    private record Window(long windowStartMs, int count) {
    }
}
