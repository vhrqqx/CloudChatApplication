package com.chatApp.cloudChat.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import com.chatApp.cloudChat.model.User;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;

class JwtServiceTest {

    private static AppUserPrincipal principal(long id) {
        User user = new User("alice", "alice@example.com", "irrelevant-hash");
        user.setId(id);
        return new AppUserPrincipal(user);
    }

    @Test
    void issuedTokenParsesBackToTheSameUserIdAndVersion() {
        JwtService jwtService = new JwtService(new JwtProperties(null, Duration.ofHours(1)));

        JwtService.IssuedToken issued = jwtService.issue(principal(42L));

        JwtService.VerifiedToken verified = jwtService.parseVerifiedToken(issued.token());
        assertEquals(42L, verified.userId());
        assertEquals(0L, verified.tokenVersion());
    }

    @Test
    void tamperedTokenIsRejected() {
        JwtService jwtService = new JwtService(new JwtProperties(null, Duration.ofHours(1)));
        String token = jwtService.issue(principal(42L)).token();

        String[] parts = token.split("\\.");
        char[] payload = parts[1].toCharArray();
        payload[0] = payload[0] == 'A' ? 'B' : 'A';
        String tampered = parts[0] + "." + new String(payload) + "." + parts[2];

        assertThrows(JwtException.class, () -> jwtService.parseVerifiedToken(tampered));
    }

    @Test
    void expiredTokenIsRejected() {
        JwtService jwtService = new JwtService(new JwtProperties(null, Duration.ofSeconds(-5)));
        String token = jwtService.issue(principal(42L)).token();

        assertThrows(ExpiredJwtException.class, () -> jwtService.parseVerifiedToken(token));
    }

    @Test
    void tokenWithoutVersionClaimIsRejected() {
        // A fixed secret lets the test re-derive the same signing key and hand-roll a token of
        // the legacy shape (no "ver" claim): such tokens must not authenticate just because
        // the signature still verifies.
        String secret = Base64.getEncoder()
                .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
        JwtService jwtService = new JwtService(new JwtProperties(secret, Duration.ofHours(1)));
        javax.crypto.SecretKey key = io.jsonwebtoken.security.Keys.hmacShaKeyFor(
                io.jsonwebtoken.io.Decoders.BASE64.decode(secret));

        String legacyToken = io.jsonwebtoken.Jwts.builder()
                .subject("42")
                .claim("email", "alice@example.com")
                .signWith(key)
                .compact();

        assertThrows(JwtException.class, () -> jwtService.parseVerifiedToken(legacyToken));
    }

    @Test
    void secretShorterThanThirtyTwoBytesIsRejected() {
        String shortSecret = Base64.getEncoder().encodeToString("too-short".getBytes(StandardCharsets.UTF_8));

        assertThrows(IllegalStateException.class,
                () -> new JwtService(new JwtProperties(shortSecret, Duration.ofHours(1))));
    }

    @Test
    void signedTokenWithoutExpirationIsRejected() {
        byte[] keyBytes = "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8);
        JwtService service = new JwtService(new JwtProperties(
                Base64.getEncoder().encodeToString(keyBytes), Duration.ofHours(1)));
        String token = io.jsonwebtoken.Jwts.builder().subject("42").claim("ver", 0L)
                .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor(keyBytes)).compact();
        assertThrows(JwtException.class, () -> service.parseVerifiedToken(token));
    }
}
