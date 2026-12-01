package com.chatApp.cloudChat.websocket;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import com.chatApp.cloudChat.model.User;
import com.chatApp.cloudChat.security.AppUserPrincipal;
import com.chatApp.cloudChat.service.ConversationMemberService;

class StompAuthorizationInterceptorTest {
    private final TokenAuthenticator authenticator = mock(TokenAuthenticator.class);
    private final ConversationMemberService members = mock(ConversationMemberService.class);
    private final StompAuthorizationInterceptor interceptor =
            new StompAuthorizationInterceptor(authenticator, members);

    private Message<byte[]> frame(StompCommand command, String destination, boolean current) {
        User user = new User("alice", "alice@example.com", "hash");
        user.setId(1L);
        AppUserPrincipal principal = new AppUserPrincipal(user);
        var identity = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        when(authenticator.isCurrent(identity)).thenReturn(current);
        var accessor = StompHeaderAccessor.create(command);
        accessor.setUser(identity);
        accessor.setDestination(destination);
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/topic/**", "/topic/*/*", "/topic/conversation/*",
            "/topic/conversation/{id}", "/topic/conversation/1/extra", "/queue/errors",
            "/user/someone/queue/errors", "/topic/contacts", "/queue/contacts",
            "/user/other/queue/contacts", "/topic/unknown", "/topic/conversation/01"})
    void rejectsUnapprovedSubscriptions(String destination) {
        var message = frame(StompCommand.SUBSCRIBE, destination, true);
        assertThrows(MessagingException.class, () -> interceptor.preSend(message, null));
        verifyNoInteractions(members);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/topic/presence", "/user/queue/errors", "/user/queue/contacts"})
    void allowsExplicitPublicAndOwnQueueDestinations(String destination) {
        var message = frame(StompCommand.SUBSCRIBE, destination, true);
        assertSame(message, interceptor.preSend(message, null));
    }

    @Test
    void conversationRequiresMembership() {
        var message = frame(StompCommand.SUBSCRIBE, "/topic/conversation/42", true);
        assertThrows(MessagingException.class, () -> interceptor.preSend(message, null));
        when(members.isMember(42L, 1L)).thenReturn(true);
        assertSame(message, interceptor.preSend(message, null));
    }

    @Test
    void revokedSessionCannotSendOrSubscribe() {
        for (StompCommand command : new StompCommand[] {StompCommand.SEND, StompCommand.SUBSCRIBE}) {
            var message = frame(command, command == StompCommand.SEND ? "/app/chat/42" : "/topic/presence", false);
            assertThrows(MessagingException.class, () -> interceptor.preSend(message, null));
        }
    }

    @Test
    void clientCannotSendDirectlyToBroker() {
        var message = frame(StompCommand.SEND, "/topic/conversation/42", true);
        assertThrows(MessagingException.class, () -> interceptor.preSend(message, null));
    }
}
