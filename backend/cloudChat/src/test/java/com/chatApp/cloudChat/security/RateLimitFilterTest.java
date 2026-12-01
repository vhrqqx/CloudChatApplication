package com.chatApp.cloudChat.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.chatApp.cloudChat.DTO.WsError;
import com.chatApp.cloudChat.exception.RateLimitExceededException;
import com.chatApp.cloudChat.model.User;
import com.chatApp.cloudChat.websocket.WsExceptionAdvice;

import tools.jackson.databind.ObjectMapper;

class RateLimitFilterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * Clears the SecurityContext after each test so authenticated principals never leak between cases.
     */
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    /**
     * Verifies that RequestRateLimiter blocks after the quota is exceeded and resets once the window elapses.
     */
    @Test
    void limiterResetsAfterWindow() {
        MutableClock clock = new MutableClock(Instant.parse("2026-11-30T00:00:00Z"));
        RequestRateLimiter limiter = new RequestRateLimiter(clock);

        assertDoesNotThrow(() -> limiter.check("msg:u:1", 2, Duration.ofSeconds(60)));
        assertDoesNotThrow(() -> limiter.check("msg:u:1", 2, Duration.ofSeconds(60)));
        RateLimitExceededException ex = assertThrows(
                RateLimitExceededException.class,
                () -> limiter.check("msg:u:1", 2, Duration.ofSeconds(60)));
        assertTrue(ex.getRetryAfterSeconds() >= 1 && ex.getRetryAfterSeconds() <= 60);

        clock.advance(Duration.ofSeconds(60));
        assertDoesNotThrow(() -> limiter.check("msg:u:1", 2, Duration.ofSeconds(60)));
    }

    /**
     * Verifies that upload rate limiting keys authenticated callers by user id, returns 429 with Retry-After,
     * and does not block a different user sharing the same IP.
     */
    @Test
    void uploadLimitIsPerUserAndReturns429Json() throws Exception {
        MutableClock clock = new MutableClock(Instant.parse("2026-11-30T00:00:00Z"));
        RateLimitFilter filter = new RateLimitFilter(new RequestRateLimiter(clock), objectMapper);

        authenticateAs(10L);
        for (int i = 0; i < RateLimitFilter.ATTACHMENT_UPLOAD_LIMIT; i++) {
            MockHttpServletResponse res = invoke(filter, "POST", "/api/v1/attachment", "10.0.0.5");
            assertEquals(200, res.getStatus());
        }

        MockHttpServletResponse blocked = invoke(filter, "POST", "/api/v1/attachment", "10.0.0.5");
        assertEquals(429, blocked.getStatus());
        assertNotNull(blocked.getHeader("Retry-After"));
        assertTrue(blocked.getContentAsString().contains("Too Many Requests"));

        // Different authenticated user behind the same NAT IP is unaffected.
        authenticateAs(20L);
        MockHttpServletResponse otherUser = invoke(filter, "POST", "/api/v1/attachment", "10.0.0.5");
        assertEquals(200, otherUser.getStatus());
    }

    /**
     * Verifies that the global per-IP cap blocks excessive API traffic and skips CORS OPTIONS preflight.
     */
    @Test
    void globalIpLimitBlocksFloodAndSkipsOptions() throws Exception {
        MutableClock clock = new MutableClock(Instant.parse("2026-11-30T00:00:00Z"));
        RateLimitFilter filter = new RateLimitFilter(new RequestRateLimiter(clock), objectMapper);

        for (int i = 0; i < RateLimitFilter.GLOBAL_IP_LIMIT; i++) {
            MockHttpServletResponse res = invoke(filter, "GET", "/api/v1/user", "10.0.9.1");
            assertEquals(200, res.getStatus());
        }

        MockHttpServletResponse blocked = invoke(filter, "GET", "/api/v1/user", "10.0.9.1");
        assertEquals(429, blocked.getStatus());

        // CORS preflight OPTIONS bypasses rate limiting.
        MockHttpServletResponse preflight = invoke(filter, "OPTIONS", "/api/v1/user", "10.0.9.1");
        assertEquals(200, preflight.getStatus());
    }

    /**
     * Verifies that WsExceptionAdvice maps RateLimitExceededException to status 429 instead of 500.
     */
    @Test
    void wsExceptionAdviceMapsRateLimitTo429() {
        WsExceptionAdvice advice = new WsExceptionAdvice();
        WsError error = advice.handle(new RateLimitExceededException("Too many requests.", 12));
        assertEquals(429, error.status());
        assertEquals("Too many requests.", error.message());
    }

    /**
     * Executes the filter against a synthetic HTTP request and returns the populated mock response.
     */
    private MockHttpServletResponse invoke(RateLimitFilter filter, String method, String path, String remoteAddr)
            throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest(method, path);
        req.setRemoteAddr(remoteAddr);
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());
        return res;
    }

    /**
     * Populates the SecurityContext with an authenticated {@link AppUserPrincipal} for the given user id.
     */
    private void authenticateAs(Long userId) {
        User user = new User("u" + userId, "u" + userId + "@example.com", "hash");
        user.setId(userId);
        AppUserPrincipal principal = new AppUserPrincipal(user);
        var auth = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant initial) {
            this.instant = initial;
        }

        /** Advances the test clock forward by the given duration. */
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
