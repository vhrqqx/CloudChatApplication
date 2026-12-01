package com.chatApp.cloudChat.websocket;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import com.chatApp.cloudChat.event.ContactEvent;
import com.chatApp.cloudChat.model.User;
import com.chatApp.cloudChat.repository.UsersRepo;
import com.chatApp.cloudChat.security.AppUserPrincipal;
import com.chatApp.cloudChat.security.JwtProperties;
import com.chatApp.cloudChat.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.*;

class ContactRoutingTest {
    @Test
    void bearerIdentityAndPrivateContactRoutingUseTheSameAccountId() {
        User recipient = new User("recipient", "recipient@example.test", "dummy");
        recipient.setId(42L);
        var users = mock(UsersRepo.class);
        when(users.findByIdAndIsDeletedFalse(42L)).thenReturn(Optional.of(recipient));
        var jwt = new JwtService(new JwtProperties(null, Duration.ofMinutes(5)));
        var token = jwt.issue(new AppUserPrincipal(recipient)).token();
        var identity = new TokenAuthenticator(jwt, users).authenticate("Bearer " + token);

        assertNotNull(identity);
        var template = mock(SimpMessagingTemplate.class);
        var event = new ContactEvent(42L, Map.of("kind", "request", "targetId", 99L));
        new OutboundRelay(template, users).onContactEvent(event);
        assertEquals("42", identity.getName());
        verify(template).convertAndSendToUser(identity.getName(), "/queue/contacts",
                Map.of("kind", "request", "targetId", 42L));
        verifyNoMoreInteractions(template);
    }
}
