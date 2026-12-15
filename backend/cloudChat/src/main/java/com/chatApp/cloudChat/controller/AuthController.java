package com.chatApp.cloudChat.controller;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chatApp.cloudChat.DTO.LoginRequest;
import com.chatApp.cloudChat.DTO.LoginResponse;
import com.chatApp.cloudChat.DTO.RegisterRequest;
import com.chatApp.cloudChat.DTO.UserResponse;
import com.chatApp.cloudChat.security.AppUserPrincipal;
import com.chatApp.cloudChat.security.AuthRateLimiter;
import com.chatApp.cloudChat.service.AuthService;
import com.chatApp.cloudChat.service.UserService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final UserService userService;
    private final AuthRateLimiter rateLimiter;

    /**
     * Constructs the auth controller with authentication, user, and rate-limiting services.
     */
    public AuthController(AuthService authService, UserService userService, AuthRateLimiter rateLimiter) {
        this.authService = authService;
        this.userService = userService;
        this.rateLimiter = rateLimiter;
    }

    /**
     * Serializes registrations so two concurrent attempts for the same email cannot both pass
     * the duplicate check (the users.email unique constraint would otherwise surface as a 500
     * for the loser, distinguishing fresh from registered emails). The lock must wrap the
     * whole service call because the transaction commits when {@code registerUser} returns.
     * A global lock is fine here: registration is low-frequency and the database is
     * single-node by design.
     */
    private static final java.util.concurrent.Semaphore REGISTRATION_SLOT = new java.util.concurrent.Semaphore(1);

    /**
     * Registers a new account after enforcing the per-IP rate limit and single-slot serialization.
     * Uses {@code getRemoteAddr()} directly so clients cannot spoof {@code X-Forwarded-For} unless
     * a trusted reverse proxy is configured via {@code server.forward-headers-strategy}.
     */
    @PostMapping("/register")
    public ResponseEntity<Void> register(@Valid @RequestBody RegisterRequest request,
                                         HttpServletRequest httpRequest) {
        rateLimiter.checkRegister(httpRequest.getRemoteAddr());
        try {
            // Absorb short bursts from an office without racing duplicate registrations.
            if (!REGISTRATION_SLOT.tryAcquire(8, java.util.concurrent.TimeUnit.SECONDS))
                return ResponseEntity.status(429).header("Retry-After", "1").build();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return ResponseEntity.status(503).build();
        }
        try {
            userService.registerUser(request);
        } finally {
            REGISTRATION_SLOT.release();
        }
        // Uniform response: identical whether or not the email was already registered — no
        // Location header (it used to carry the new id, another existence tell). Validation
        // failures still 400 before this point, but format validity says nothing about
        // account existence.
        return ResponseEntity.accepted().build();
    }

    /**
     * Authenticates a user and issues a JWT after enforcing per-IP and per-email rate limits.
     */
    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request,
                                               HttpServletRequest httpRequest) {
        rateLimiter.checkLogin(httpRequest.getRemoteAddr(), request.userEmail());
        return ResponseEntity.ok()
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(authService.login(request));
    }

    @GetMapping("/me")
    public UserResponse me(@AuthenticationPrincipal AppUserPrincipal principal) {
        return userService.findByUserIdAndIsDeletedFalse(principal.getId());
    }
    
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal AppUserPrincipal principal) {
        userService.revokeSessions(principal.getId(), principal.getTokenVersion());
        return ResponseEntity.noContent().build();
    }
}
