package com.chatApp.cloudChat.websocket;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.concurrent.ScheduledFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.messaging.SessionConnectedEvent;

import com.chatApp.cloudChat.event.SessionRevocationEvent;
import com.chatApp.cloudChat.model.User;
import com.chatApp.cloudChat.security.AppUserPrincipal;

class StompSessionRegistryTest {
    private final TokenAuthenticator authenticator = mock(TokenAuthenticator.class);
    private final TaskScheduler scheduler = mock(TaskScheduler.class);
    private final WebSocketSession socket = mock(WebSocketSession.class);
    private final ScheduledFuture<?> expiration = mock(ScheduledFuture.class);
    private final com.chatApp.cloudChat.repository.ConversationMemberRepo members = mock(com.chatApp.cloudChat.repository.ConversationMemberRepo.class);
    private final StompSessionRegistry registry = new StompSessionRegistry(authenticator, scheduler, members);
    private UsernamePasswordAuthenticationToken identity;
    private final Instant expiresAt = Instant.now().plusSeconds(3600);

    @BeforeEach
    void setUp() throws Exception {
        User user = new User("alice", "alice@example.com", "hash");
        user.setId(1L);
        AppUserPrincipal principal = new AppUserPrincipal(user);
        identity = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        identity.setDetails(expiresAt);
        when(authenticator.isCurrent(identity)).thenReturn(true);
        when(socket.getId()).thenReturn("session-1");
        when(socket.isOpen()).thenReturn(true);
        doReturn(expiration).when(scheduler).schedule(any(Runnable.class), eq(expiresAt));
        registry.decorate(mock(WebSocketHandler.class)).afterConnectionEstablished(socket);
        registry.onStompConnected(new SessionConnectedEvent(this, message(SimpMessageType.CONNECT_ACK), identity));
    }

    private Message<byte[]> message(SimpMessageType type) {
        var headers = SimpMessageHeaderAccessor.create(type);
        headers.setSessionId("session-1");
        return MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
    }

    @Test
    void roomDeliveryChecksCurrentMembershipEvenWithAValidSession() {
        var headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        headers.setSessionId("session-1");
        headers.setDestination("/topic/conversation/10");
        var frame = MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
        when(members.existsByConversation_IdAndUser_Id(10L, 1L)).thenReturn(true, false);
        assertTrue(registry.allowOutbound(frame));
        assertFalse(registry.allowOutbound(frame));
    }

    @Test
    void passiveSocketClosesAtTokenExpiration() throws Exception {
        ArgumentCaptor<Runnable> callback = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).schedule(callback.capture(), eq(expiresAt));
        callback.getValue().run();
        verify(socket).close(CloseStatus.GOING_AWAY);
        verify(expiration).cancel(false);
        assertFalse(registry.allowOutbound(message(SimpMessageType.MESSAGE)));
    }

    @Test
    void revocationClosesSocketAndCancelsTimer() throws Exception {
        assertTrue(registry.allowOutbound(message(SimpMessageType.MESSAGE)));
        registry.onSessionRevocation(new SessionRevocationEvent(1L));
        verify(socket).close(CloseStatus.GOING_AWAY);
        verify(expiration).cancel(false);
        assertFalse(registry.allowOutbound(message(SimpMessageType.MESSAGE)));
    }

    @Test
    void deliveryIsBlockedEvenBeforeRevocationEventArrives() throws Exception {
        when(authenticator.isCurrent(identity)).thenReturn(false);
        assertFalse(registry.allowOutbound(message(SimpMessageType.MESSAGE)));
        verify(socket).close(CloseStatus.GOING_AWAY);
    }

    @Test
    void disconnectCancelsExpirationTask() throws Exception {
        registry.decorate(mock(WebSocketHandler.class)).afterConnectionClosed(socket, CloseStatus.NORMAL);
        verify(expiration).cancel(false);
        assertFalse(registry.allowOutbound(message(SimpMessageType.MESSAGE)));
    }
}
