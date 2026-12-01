package com.chatApp.cloudChat.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import com.chatApp.cloudChat.model.User;
import com.chatApp.cloudChat.repository.UsersRepo;
import com.chatApp.cloudChat.security.AppUserPrincipal;
import com.chatApp.cloudChat.security.JwtProperties;
import com.chatApp.cloudChat.security.JwtService;

class TokenAuthenticatorTest {

    @Test
    void connectedIdentityStopsValidatingAfterRotationOrExpiry() {
        JwtService jwtService = new JwtService(new JwtProperties(null, Duration.ofHours(1)));
        UsersRepo usersRepo = Mockito.mock(UsersRepo.class);
        TokenAuthenticator authenticator = new TokenAuthenticator(jwtService, usersRepo);
        User user = user(1L, 0);
        Mockito.when(usersRepo.findByIdAndIsDeletedFalse(1L)).thenReturn(Optional.of(user));
        var identity = authenticator.authenticate("Bearer " + jwtService.issue(new AppUserPrincipal(user)).token());
        assertTrue(authenticator.isCurrent(identity));
        user.bumpTokenVersion();
        assertFalse(authenticator.isCurrent(identity));

        var fresh = (org.springframework.security.authentication.UsernamePasswordAuthenticationToken)
                authenticator.authenticate("Bearer " + jwtService.issue(new AppUserPrincipal(user)).token());
        fresh.setDetails(Instant.now().minusSeconds(1));
        assertFalse(authenticator.isCurrent(fresh));
    }

    /** Builds a user row at the given credential generation (tokenVersion). */
    private static User user(long id, long tokenVersion) {
        User user = new User("alice", "alice@example.com", "irrelevant-hash");
        user.setId(id);
        for (long i = 0; i < tokenVersion; i++) {
            user.bumpTokenVersion();
        }
        return user;
    }

    @Test
    void tokenFromEarlierCredentialGenerationIsRejected() {
        JwtService jwtService = new JwtService(new JwtProperties(null, Duration.ofHours(1)));
        UsersRepo usersRepo = Mockito.mock(UsersRepo.class);
        TokenAuthenticator authenticator = new TokenAuthenticator(jwtService, usersRepo);

        User userAfterRotation = user(1L, 1);
        Mockito.when(usersRepo.findByIdAndIsDeletedFalse(1L)).thenReturn(Optional.of(userAfterRotation));

        // A token issued before the password rotation still verifies cryptographically but
        // binds the previous credential generation — it must not authenticate.
        String staleToken = jwtService.issue(new AppUserPrincipal(user(1L, 0))).token();
        assertNull(authenticator.authenticate("Bearer " + staleToken));

        String currentToken = jwtService.issue(new AppUserPrincipal(userAfterRotation)).token();
        var authentication = authenticator.authenticate("Bearer " + currentToken);
        assertNotNull(authentication);
        assertEquals(1L, ((AppUserPrincipal) authentication.getPrincipal()).getTokenVersion());
    }

    @Test
    void deletedUserIsRejectedAsBefore() {
        JwtService jwtService = new JwtService(new JwtProperties(null, Duration.ofHours(1)));
        UsersRepo usersRepo = Mockito.mock(UsersRepo.class);
        TokenAuthenticator authenticator = new TokenAuthenticator(jwtService, usersRepo);

        Mockito.when(usersRepo.findByIdAndIsDeletedFalse(1L)).thenReturn(Optional.empty());
        String token = jwtService.issue(new AppUserPrincipal(user(1L, 0))).token();

        assertNull(authenticator.authenticate("Bearer " + token));
    }
}
