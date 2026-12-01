package com.chatApp.cloudChat.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import com.chatApp.cloudChat.exception.RateLimitExceededException;

class AuthRateLimiterTest {

    @Test
    void registerBlocksAfterIpLimitAndResetsAfterWindow() {
        MutableClock clock = new MutableClock(Instant.parse("2026-11-30T00:00:00Z"));
        AuthRateLimiter limiter = new AuthRateLimiter(clock);

        for (int i = 0; i < AuthRateLimiter.REGISTER_LIMIT_PER_IP; i++) {
            assertDoesNotThrow(() -> limiter.checkRegister("10.0.0.1"));
        }

        RateLimitExceededException ex = assertThrows(
                RateLimitExceededException.class,
                () -> limiter.checkRegister("10.0.0.1"));
        assertTrue(ex.getRetryAfterSeconds() >= 1 && ex.getRetryAfterSeconds() <= 60);

        // Another IP is unaffected.
        assertDoesNotThrow(() -> limiter.checkRegister("10.0.0.2"));

        // Advancing past the 1-minute window restores quota.
        clock.advance(AuthRateLimiter.WINDOW);
        assertDoesNotThrow(() -> limiter.checkRegister("10.0.0.1"));
    }

    @Test
    void loginBlocksTargetedEmailAcrossDifferentIps() {
        MutableClock clock = new MutableClock(Instant.parse("2026-11-30T00:00:00Z"));
        AuthRateLimiter limiter = new AuthRateLimiter(clock);

        for (int i = 0; i < AuthRateLimiter.LOGIN_LIMIT_PER_EMAIL; i++) {
            String ip = "10.0.1." + i;
            assertDoesNotThrow(() -> limiter.checkLogin(ip, "Victim@Example.com"));
        }

        // Case-insensitive match blocks the 11th attempt from a fresh IP.
        assertThrows(RateLimitExceededException.class,
                () -> limiter.checkLogin("10.0.1.99", "victim@example.com"));
    }

    @Test
    void loginBlocksSingleIpAcrossDifferentEmails() {
        MutableClock clock = new MutableClock(Instant.parse("2026-11-30T00:00:00Z"));
        AuthRateLimiter limiter = new AuthRateLimiter(clock);

        for (int i = 0; i < AuthRateLimiter.LOGIN_LIMIT_PER_IP; i++) {
            String email = "user" + i + "@example.com";
            assertDoesNotThrow(() -> limiter.checkLogin("10.0.2.1", email));
        }

        assertThrows(RateLimitExceededException.class,
                () -> limiter.checkLogin("10.0.2.1", "fresh@example.com"));
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant initial) {
            this.instant = initial;
        }

        /** Advances the clock forward by the given duration. */
        void advance(Duration duration) {
            this.instant = this.instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
