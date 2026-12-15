package com.chatApp.cloudChat.security;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import com.chatApp.cloudChat.DTO.ErrorResponse;
import com.chatApp.cloudChat.exception.RateLimitExceededException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.ObjectMapper;

/**
 * Applies per-IP DDoS caps and per-user/IP anti-spam limits across REST and WebSocket handshake routes.
 *
 * <p>Deliberately not a Spring bean (instantiated by {@code SecurityConfig} after
 * {@code JwtAuthenticationFilter}) so Boot does not register it twice and authenticated requests
 * are keyed by user id rather than penalizing shared NAT IPs.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    static final int GLOBAL_IP_LIMIT = 300;
    static final int PASSWORD_CHANGE_LIMIT = 5;
    static final int ATTACHMENT_UPLOAD_LIMIT = 10;
    static final int ATTACHMENT_DOWNLOAD_LIMIT = 60;
    static final int MESSAGE_SEND_LIMIT = 60;
    static final int FRIEND_REQUEST_LIMIT = 15;
    static final int CONVERSATION_MUTATION_LIMIT = 15;
    static final int NEBULA_MUTATION_LIMIT = 30;

    private final RequestRateLimiter rateLimiter;
    private final ObjectMapper objectMapper;

    /**
     * Constructs the filter with the shared rate limiter and JSON serializer for 429 responses.
     */
    public RateLimitFilter(RequestRateLimiter rateLimiter, ObjectMapper objectMapper) {
        this.rateLimiter = rateLimiter;
        this.objectMapper = objectMapper;
    }

    /**
     * Checks global IP and route-specific rate limits before forwarding the request down the chain.
     * Skips CORS preflight OPTIONS requests and writes a JSON 429 with {@code Retry-After} on overflow.
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String method = request.getMethod();
        if (HttpMethod.OPTIONS.matches(method)) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = request.getRequestURI();
        String clientIp = request.getRemoteAddr();
        String subject = resolveSubject(clientIp);

        try {
            // Coarse per-IP ceiling protects all /api and /ws endpoints against application-layer floods.
            if (path.startsWith("/api/") || path.startsWith("/ws")) {
                if (subject.startsWith("u:")) {
                    rateLimiter.check("global:" + subject, GLOBAL_IP_LIMIT);
                    rateLimiter.check("shared:ip:" + clientIp, GLOBAL_IP_LIMIT * 10);
                } else {
                    rateLimiter.check("global:ip:" + clientIp, GLOBAL_IP_LIMIT);
                }
            }
            enforceRouteLimit(method, path, subject);
        } catch (RateLimitExceededException ex) {
            log.warn("{} {} - 429: {}", method, path, ex.getMessage());
            writeTooManyRequests(response, path, ex);
            return;
        }

        filterChain.doFilter(request, response);
    }

    /**
     * Enforces stricter per-endpoint limits on spam-prone or resource-heavy routes.
     * Matches HTTP method and path prefix to pick the corresponding bucket and per-minute quota.
     */
    private void enforceRouteLimit(String method, String path, String subject) {
        if ("/api/v1/user/lookup".equals(path)) {
            rateLimiter.check("lookup:" + subject, 30);
        } else if ("PUT".equals(method) && "/api/v1/user/me/password".equals(path)) {
            rateLimiter.check("pwd:" + subject, PASSWORD_CHANGE_LIMIT);
        } else if ("PUT".equals(method) && "/api/v1/avatars/me".equals(path)) {
            rateLimiter.check("avatar:" + subject, ATTACHMENT_UPLOAD_LIMIT);
        } else if ("POST".equals(method) && "/api/v1/attachment".equals(path)) {
            rateLimiter.check("upload:" + subject, ATTACHMENT_UPLOAD_LIMIT);
        } else if ("GET".equals(method) && path.startsWith("/api/v1/attachment/") && path.endsWith("/download")) {
            rateLimiter.check("download:" + subject, ATTACHMENT_DOWNLOAD_LIMIT);
        } else if ("PUT".equals(method) && path.startsWith("/api/v1/message/") && (path.endsWith("/reaction") || path.endsWith("/vote"))) {
            rateLimiter.check("reaction:" + subject, MESSAGE_SEND_LIMIT);
        } else if ("POST".equals(method) && "/api/v1/message".equals(path)) {
            // Shared key prefix ("msg:") with WebSocket ChatController.send so callers cannot bypass via WS.
            rateLimiter.check("msg:" + subject, MESSAGE_SEND_LIMIT);
        } else if ("POST".equals(method) && "/api/v1/friend-request".equals(path)) {
            rateLimiter.check("friend:" + subject, FRIEND_REQUEST_LIMIT);
        } else if ("POST".equals(method)
                && ("/api/v1/conversation".equals(path) || "/api/v1/conversation-member".equals(path))) {
            rateLimiter.check("convo:" + subject, CONVERSATION_MUTATION_LIMIT);
        } else if (("POST".equals(method) && "/api/v1/nebula".equals(path))
                || ("PATCH".equals(method) && path.startsWith("/api/v1/nebula/"))) {
            rateLimiter.check("nebula:" + subject, NEBULA_MUTATION_LIMIT);
        }
    }

    /**
     * Returns {@code u:<id>} when the security context holds an authenticated principal,
     * falling back to {@code ip:<remoteAddr>} for anonymous callers.
     */
    private static String resolveSubject(String clientIp) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof AppUserPrincipal user) {
            return "u:" + user.getId();
        }
        return "ip:" + clientIp;
    }

    /**
     * Serializes a standard {@link ErrorResponse} with HTTP 429 and the {@code Retry-After} header.
     */
    private void writeTooManyRequests(HttpServletResponse response,
                                      String path,
                                      RateLimitExceededException ex) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", String.valueOf(ex.getRetryAfterSeconds()));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getOutputStream(), new ErrorResponse(
                HttpStatus.TOO_MANY_REQUESTS.value(),
                HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                ex.getMessage(),
                path));
    }
}
