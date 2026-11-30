package com.chatApp.cloudChat.websocket;

import java.io.IOException;
import java.security.Principal;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.handler.WebSocketHandlerDecoratorFactory;
import org.springframework.web.socket.messaging.SessionConnectedEvent;

import com.chatApp.cloudChat.event.SessionRevocationEvent;
import com.chatApp.cloudChat.security.AppUserPrincipal;

/**
 * Tracks which live {@link WebSocketSession}s belong to which user id, and closes them on
 * demand. Membership is checked when a subscription is created; without this registry a
 * revoked member's session would keep receiving the conversation topic until the socket
 * happened to die — and heartbeats actively keep it alive. Authorization lifecycle therefore
 * publishes {@link SessionRevocationEvent} and this registry force-closes the sessions, which
 * tears down their subscriptions with them.
 *
 * <p>Sessions are captured at the raw handshake ({@link #decorate(WebSocketHandler)}, via
 * WebSocketConfig's decorator factory) because identity only arrives with the STOMP CONNECT
 * frame later; the {@link SessionConnectedEvent} associates the session id with a user. The
 * STOMP session id equals the underlying WebSocket session id, so the association directly
 * addresses the session object to close.
 */
@Component
public class StompSessionRegistry implements WebSocketHandlerDecoratorFactory {

    private static final Logger log = LoggerFactory.getLogger(StompSessionRegistry.class);

    // WebSocket session id -> session (captured at handshake, before identity exists)
    private final ConcurrentMap<String, WebSocketSession> sessionsById = new ConcurrentHashMap<>();
    // user id -> that user's live session ids
    private final ConcurrentMap<Long, Set<String>> sessionIdsByUserId = new ConcurrentHashMap<>();
    // session id -> user id (for disconnect cleanup)
    private final ConcurrentMap<String, Long> userIdBySessionId = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Authentication> identities = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, ScheduledFuture<?>> expirationTasks = new ConcurrentHashMap<>();
    private final TokenAuthenticator tokenAuthenticator;
    private final TaskScheduler expirationScheduler;
    private final com.chatApp.cloudChat.repository.ConversationMemberRepo members;

    public StompSessionRegistry(TokenAuthenticator tokenAuthenticator,
            @Qualifier("sessionExpirationScheduler") TaskScheduler expirationScheduler,
            com.chatApp.cloudChat.repository.ConversationMemberRepo members) {
        this.members = members;
        this.tokenAuthenticator = tokenAuthenticator;
        this.expirationScheduler = expirationScheduler;
    }

    @EventListener
    public void onStompConnected(SessionConnectedEvent event) {
        Principal principal = event.getUser();
        if (!(principal instanceof Authentication authentication)
                || !(authentication.getPrincipal() instanceof AppUserPrincipal user)) {
            return;
        }
        String sessionId = SimpMessageHeaderAccessor.getSessionId(event.getMessage().getHeaders());
        if (sessionId == null) {
            return;
        }
        userIdBySessionId.put(sessionId, user.getId());
        sessionIdsByUserId.compute(user.getId(), (id, existing) -> {
            Set<String> sessions = existing == null ? ConcurrentHashMap.newKeySet() : existing;
            sessions.add(sessionId);
            return sessions;
        });
        identities.put(sessionId, authentication);
        // Check again after registration: a password change may have committed during CONNECT.
        if (!tokenAuthenticator.isCurrent(authentication)) {
            closeSession(sessionId);
            return;
        }
        Instant expiresAt = (Instant) authentication.getDetails();
        ScheduledFuture<?> task = expirationScheduler.schedule(() -> closeSession(sessionId), expiresAt);
        if (task != null) {
            expirationTasks.put(sessionId, task);
            if (!sessionsById.containsKey(sessionId)) {
                cancelExpiration(sessionId);
            }
        }
    }

    /**
     * Force-closes every live session of the given user. Used when authorization is revoked
     * (membership removal, self-leave, account deletion): subscriptions die with the socket,
     * so revocation takes effect immediately instead of when the client reconnects.
     */
    public void closeAllSessions(Long userId) {
        Set<String> sessionIds = sessionIdsByUserId.remove(userId);
        if (sessionIds == null) {
            return;
        }
        for (String sessionId : sessionIds) {
            closeSession(sessionId);
        }
    }

    private void closeSession(String sessionId) {
        WebSocketSession session = sessionsById.get(sessionId);
        forget(sessionId);
        if (session != null && session.isOpen()) {
            try {
                session.close(CloseStatus.GOING_AWAY);
            } catch (IOException e) {
                log.debug("Failed to close revoked session {}: {}", sessionId, e.toString());
            }
        }
    }

    /** Block delivery too, including passive subscribers and sockets racing revocation. */
    public boolean allowOutbound(Message<?> message) {
        if (SimpMessageHeaderAccessor.getMessageType(message.getHeaders()) != SimpMessageType.MESSAGE) {
            return true;
        }
        String sessionId = SimpMessageHeaderAccessor.getSessionId(message.getHeaders());
        if (sessionId == null) {
            return false;
        }
        Authentication identity = identities.get(sessionId);
        if (!tokenAuthenticator.isCurrent(identity)) {
            closeSession(sessionId);
            return false;
        }
        String destination = SimpMessageHeaderAccessor.getDestination(message.getHeaders());
        String prefix = "/topic/conversation/";
        if (destination != null && destination.startsWith(prefix)) {
            try {
                long room = Long.parseLong(destination.substring(prefix.length()));
                return members.existsByConversation_IdAndUser_Id(room, StompUsers.userOf(identity).getId());
            } catch (NumberFormatException invalidDestination) {
                return false;
            }
        }
        return true;
    }

    private void cancelExpiration(String sessionId) {
        ScheduledFuture<?> task = expirationTasks.remove(sessionId);
        if (task != null) {
            task.cancel(false);
        }
    }

    private void forget(String sessionId) {
        if (sessionId == null) {
            return;
        }
        sessionsById.remove(sessionId);
        identities.remove(sessionId);
        cancelExpiration(sessionId);
        Long userId = userIdBySessionId.remove(sessionId);
        if (userId != null) {
            sessionIdsByUserId.computeIfPresent(userId, (id, sessions) -> {
                sessions.remove(sessionId);
                return sessions.isEmpty() ? null : sessions;
            });
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onSessionRevocation(SessionRevocationEvent event) {
        closeAllSessions(event.userId());
    }

    @Override
    public WebSocketHandler decorate(WebSocketHandler handler) {
        return new WebSocketHandlerDecorator(handler) {
            @Override
            public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                sessionsById.put(session.getId(), session);
                super.afterConnectionEstablished(session);
            }

            @Override
            public void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus) throws Exception {
                forget(session.getId());
                super.afterConnectionClosed(session, closeStatus);
            }
        };
    }
}
