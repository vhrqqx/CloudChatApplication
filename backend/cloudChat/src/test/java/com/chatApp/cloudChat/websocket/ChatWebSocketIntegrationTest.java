package com.chatApp.cloudChat.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Type;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import com.chatApp.cloudChat.DTO.ConversationResponse;
import com.chatApp.cloudChat.DTO.CreateConversationRequest;
import com.chatApp.cloudChat.DTO.LoginRequest;
import com.chatApp.cloudChat.DTO.LoginResponse;
import com.chatApp.cloudChat.DTO.MessageResponse;
import com.chatApp.cloudChat.DTO.PresenceSignal;
import com.chatApp.cloudChat.DTO.RegisterRequest;
import com.chatApp.cloudChat.DTO.SendMessageRequest;
import com.chatApp.cloudChat.DTO.TypingSignal;
import com.chatApp.cloudChat.DTO.WsError;
import com.chatApp.cloudChat.model.ConversationType;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * Real STOMP client against a real server (section 14 of cloudchat-websocket-plan.md).
 *
 * <p>Every connect goes through one overload: {@code connectAsync(url, wsHeaders, stompHeaders,
 * handler)}, because {@code WebSocketStompClient} has no {@code (String, StompHeaders)} variant.
 * The handler is the trick that lets tests observe ERROR frames: after CONNECT, ERRORs from
 * rejected SUBSCRIBEs are delivered through {@code handleFrame}, whose {@code message} header
 * carries the interceptor's text ("You are not a member of conversation ...").
 */
@org.springframework.test.context.ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ChatWebSocketIntegrationTest {

    @AfterEach
    void stopClient() {
        if (stomp != null) {
            stomp.stop();
        }
    }

    @Test
    void wildcardSubscriptionIsRejected() throws Exception {
        TestUser outsider = registerAndLogin("outsider");
        StompConnection connection = connect(outsider.token());
        subscribeTo(connection.session(), "/topic/**", MessageResponse.class);
        String error = connection.errors().poll(5, TimeUnit.SECONDS);
        assertNotNull(error);
        assertEquals(true, error.contains("not allowed"));
    }

    @Test
    void passwordChangeClosesExistingSocketAndRejectsOldToken() throws Exception {
        TestUser user = registerAndLogin("rotation");
        StompConnection connection = connect(user.token());
        rest.put().uri("/api/v1/user/me/password")
                .headers(headers -> headers.setBearerAuth(user.token()))
                .body(new com.chatApp.cloudChat.DTO.UpdatePasswordRequest("password1234", "newPassword1234"))
                .exchange().expectStatus().isEqualTo(HttpStatus.NO_CONTENT);
        awaitSessionClose(connection.session());
        assertThrows(ExecutionException.class, () -> connectAsync(user.token()).get(5, TimeUnit.SECONDS));
        LoginResponse login = rest.post().uri("/api/v1/auth/login")
                .body(new LoginRequest(user.email(), "newPassword1234"))
                .exchange().expectStatus().isEqualTo(HttpStatus.OK)
                .expectBody(LoginResponse.class).returnResult().getResponseBody();
        assertEquals(true, connect(login.accessToken()).session().isConnected());
    }

    @Test
    void logoutRevokesBothExistingSocketsAndTheOldBearerToken() throws Exception {
        TestUser user = registerAndLogin("logout");
        var first = connect(user.token());
        var second = connect(user.token());

        rest.post().uri("/api/v1/auth/logout")
                .headers(headers -> headers.setBearerAuth(user.token()))
                .exchange().expectStatus().isEqualTo(HttpStatus.NO_CONTENT);
        awaitSessionClose(first.session());
        awaitSessionClose(second.session());

        rest.get().uri("/api/v1/auth/me")
                .headers(headers -> headers.setBearerAuth(user.token()))
                .exchange().expectStatus().isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThrows(ExecutionException.class, () -> connectAsync(user.token()).get(5, TimeUnit.SECONDS));

        LoginResponse fresh = rest.post().uri("/api/v1/auth/login")
                .body(new LoginRequest(user.email(), "password1234"))
                .exchange().expectStatus().isEqualTo(HttpStatus.OK)
                .expectBody(LoginResponse.class).returnResult().getResponseBody();
        assertNotNull(fresh);
        assertEquals(true, connect(fresh.accessToken()).session().isConnected());
    }

    @Test
    void directoryOmitsEmailWhileMeReturnsOwnEmail() {
        TestUser user = registerAndLogin("privacy");
        rest.post().uri("/api/v1/auth/login")
                .body(new LoginRequest(user.email(), "password1234"))
                .exchange().expectStatus().isEqualTo(HttpStatus.OK)
                .expectBody().jsonPath("$.user.email").isEqualTo(user.email());
        rest.get().uri("/api/v1/user/" + user.id())
                .headers(headers -> headers.setBearerAuth(user.token()))
                .exchange().expectStatus().isEqualTo(HttpStatus.OK)
                .expectBody().jsonPath("$.id").isEqualTo((int) user.id())
                .jsonPath("$.email").doesNotExist();
        rest.get().uri("/api/v1/user?sort=id,desc")
                .headers(headers -> headers.setBearerAuth(user.token()))
                .exchange().expectStatus().isEqualTo(HttpStatus.OK)
                .expectBody().jsonPath("$.content[0].username").exists()
                .jsonPath("$.content[0].email").doesNotExist();
        rest.get().uri("/api/v1/auth/me")
                .headers(headers -> headers.setBearerAuth(user.token()))
                .exchange().expectStatus().isEqualTo(HttpStatus.OK)
                .expectBody().jsonPath("$.email").isEqualTo(user.email());
    }

    @Test
    void avatarIsOwnedByCurrentUserAndRemovedWithAccount() throws Exception {
        var owner = registerAndLogin("portrait");
        var viewer = registerAndLogin("viewer");
        String path = "/api/v1/avatars?ids=" + owner.id() + "," + viewer.id();
        var jpeg = org.springframework.http.MediaType.IMAGE_JPEG;
        rest.get().uri(path).exchange().expectStatus().is4xxClientError();
        rest.put().uri("/api/v1/avatars/me").headers(h -> h.setBearerAuth(owner.token()))
                .contentType(jpeg).body(new byte[] {1, 2, 3}).exchange().expectStatus().isBadRequest();

        var image = new java.awt.image.BufferedImage(320, 320, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var bytes = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "jpeg", bytes);
        rest.put().uri("/api/v1/avatars/me").headers(h -> h.setBearerAuth(owner.token()))
                .contentType(jpeg).body(bytes.toByteArray()).exchange().expectStatus().isOk();
        rest.get().uri(path).headers(h -> h.setBearerAuth(viewer.token())).exchange().expectStatus().isOk()
                .expectBody().jsonPath("$['" + owner.id() + "']").isNotEmpty()
                .jsonPath("$['" + viewer.id() + "']").doesNotExist();
        rest.delete().uri("/api/v1/user/me").headers(h -> h.setBearerAuth(owner.token()))
                .exchange().expectStatus().isNoContent();
        rest.get().uri(path).headers(h -> h.setBearerAuth(viewer.token())).exchange().expectStatus().isOk()
                .expectBody().jsonPath("$").isEmpty();
    }

    @LocalServerPort
    private int port;

    @Autowired
    private RestTestClient rest;

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    @Autowired
    private com.chatApp.cloudChat.service.UserService userService;

    @Test
    void rolledBackPasswordChangeDoesNotRevokeSocketOrToken() throws Exception {
        TestUser user = registerAndLogin("rollback");
        StompConnection connection = connect(user.token());
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            userService.updatePassword(
                    new com.chatApp.cloudChat.DTO.UpdatePasswordRequest("password1234", "newPassword1234"), user.id());
            status.setRollbackOnly();
        });
        assertEquals(true, connection.session().isConnected());
        rest.get().uri("/api/v1/user/" + user.id())
                .headers(headers -> headers.setBearerAuth(user.token()))
                .exchange().expectStatus().isEqualTo(HttpStatus.OK);
    }

    private WebSocketStompClient stomp;
    private String wsUrl;

    @BeforeEach
    void setUp() {
        ObjectMapper clientMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new MappingJackson2MessageConverter(clientMapper));
        this.stomp = client;
        this.wsUrl = "ws://localhost:" + port + "/ws";
    }

    private record TestUser(long id, String email, String token) {
    }

    private record StompConnection(StompSession session, BlockingQueue<String> errors) {
    }

    // --- REST bootstrap ---------------------------------------------------------------

    private TestUser registerAndLogin(String prefix) {
        String email = prefix + "-" + System.nanoTime() + "@itest.example";
        // Uniform registration response: 202 with an empty body and no Location header —
        // the response reveals nothing about whether the email is registered.
        rest.post().uri("/api/v1/auth/register")
                .body(new RegisterRequest(prefix + "-user", email, "password1234"))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.ACCEPTED)
                .expectBody().isEmpty();

        LoginResponse login = rest.post().uri("/api/v1/auth/login")
                .body(new LoginRequest(email, "password1234"))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.OK)
                .expectBody(LoginResponse.class).returnResult().getResponseBody();

        assertNotNull(login.accessToken());
        return new TestUser(login.user().id(), email, login.accessToken());
    }

    @Autowired
    private com.chatApp.cloudChat.service.FriendService friends;

    // Isolate account setup from the shared localhost quota. AuthRateLimiterTest covers that quota.
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.chatApp.cloudChat.security.AuthRateLimiter authRateLimiter;

    private long makeConversation(TestUser owner, Set<Long> memberIds) {
        var invited = new java.util.HashSet<>(memberIds);
        while (invited.size() < 2) invited.add(registerAndLogin("member" + invited.size()).id());
        for (Long id : invited) {
            String request = friends.send(owner.id(), new com.chatApp.cloudChat.DTO.CreateFriendRequest(id, null));
            friends.accept(id, Long.valueOf(request));
        }
        ConversationResponse response = rest.post().uri("/api/v1/conversation")
                .headers(headers -> headers.setBearerAuth(owner.token()))
                .body(new CreateConversationRequest(ConversationType.GROUP, invited))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.CREATED)
                .expectBody(ConversationResponse.class).returnResult().getResponseBody();
        return response.id();
    }

    private String getMessageHistory(TestUser viewer, long conversationId) {
        return rest.get().uri("/api/v1/message?conversationId=" + conversationId)
                .headers(headers -> headers.setBearerAuth(viewer.token()))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.OK)
                .expectBody(String.class).returnResult().getResponseBody();
    }

    // --- WebSocket helpers ------------------------------------------------------------

    /** Connects, returning the session plus a queue of ERROR-frame {@code message} headers. */
    private StompConnection connect(String token) throws Exception {
        BlockingQueue<String> errors = new LinkedBlockingQueue<>();
        StompHeaders connectHeaders = new StompHeaders();
        if (token != null) {
            connectHeaders.add(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        StompSession session = stomp.connectAsync(wsUrl, new WebSocketHttpHeaders(), connectHeaders,
                new ErrorRecordingHandler(errors)).get(5, TimeUnit.SECONDS);
        return new StompConnection(session, errors);
    }

    private CompletableFuture<StompSession> connectAsync(String token) {
        StompHeaders connectHeaders = new StompHeaders();
        if (token != null) {
            connectHeaders.add(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return stomp.connectAsync(wsUrl, new WebSocketHttpHeaders(), connectHeaders,
                new ErrorRecordingHandler(new LinkedBlockingQueue<>()));
    }

    private <T> BlockingQueue<T> subscribeTo(StompSession session, String destination, Class<T> payloadType) {
        BlockingQueue<T> queue = new LinkedBlockingQueue<>();
        session.subscribe(destination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return payloadType;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                queue.add(payloadType.cast(payload));
            }
        });
        return queue;
    }

    private static final class ErrorRecordingHandler extends StompSessionHandlerAdapter {
        private final BlockingQueue<String> errors;

        private ErrorRecordingHandler(BlockingQueue<String> errors) {
            this.errors = errors;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            // ERROR frame: the reason lives in the `message` header, the body in the payload.
            errors.add(headers.getFirst("message"));
        }

        @Override
        public void handleException(StompSession session, StompCommand command,
                                    StompHeaders headers, byte[] payload, Throwable ex) {
            errors.add("client-invoke " + ex.getMessage());
        }
    }

    @Autowired
    private org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler broker;

    private void awaitSubscribers(long room, int count) {
        var probe = org.springframework.messaging.support.MessageBuilder.withPayload("")
                .setHeader("simpDestination", "/topic/conversation/" + room)
                .setHeader("simpMessageType", org.springframework.messaging.simp.SimpMessageType.MESSAGE)
                .build();
        org.awaitility.Awaitility.await().atMost(5, TimeUnit.SECONDS).until(() ->
                broker.getSubscriptionRegistry().findSubscriptions(probe).size() >= count);
    }

    // --- the tests --------------------------------------------------------------------

    @Test
    void connectWithoutTokenIsRejected() {
        CompletableFuture<StompSession> future = connectAsync(null);
        assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
    }

    @Test
    void connectWithTamperedTokenIsRejected() {
        CompletableFuture<StompSession> future = connectAsync("garbage-token");
        assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
    }

    @Test
    void messageSentByAMemberReachesMembersAndIsPersisted() throws Exception {
        TestUser alice = registerAndLogin("alice");
        TestUser bob = registerAndLogin("bob");
        long conversationId = makeConversation(alice, Set.of(bob.id()));

        StompConnection aliceConnection = connect(alice.token());
        StompConnection bobConnection = connect(bob.token());
        BlockingQueue<MessageResponse> aliceQueue =
                subscribeTo(aliceConnection.session(), "/topic/conversation/" + conversationId, MessageResponse.class);
        BlockingQueue<MessageResponse> bobQueue =
                subscribeTo(bobConnection.session(), "/topic/conversation/" + conversationId, MessageResponse.class);

        awaitSubscribers(conversationId, 2);
        aliceConnection.session().send("/app/chat/" + conversationId,
                new SendMessageRequest("Hello from Alice"));

        MessageResponse received = bobQueue.poll(5, TimeUnit.SECONDS);
        assertNotNull(received, () -> "Missing broadcast. Client errors " + bobConnection.errors() + " / " + aliceConnection.errors());
        assertEquals(conversationId, received.conversationId());
        assertEquals(alice.id(), received.senderId());
        assertEquals("Hello from Alice", received.content());

        MessageResponse echo = aliceQueue.poll(5, TimeUnit.SECONDS);
        assertNotNull(echo, "The sender's own subscriber hears the broadcast too");
        assertEquals("Hello from Alice", echo.content());

        // Same data from both transports: the REST history endpoint sees the row.
        String history = getMessageHistory(bob, conversationId);
        assertNotNull(history);
        assertEquals(true, history.contains("Hello from Alice"));
    }

    @Test
    void restMessageReachesSubscriberWithUnicodeAfterCommit() throws Exception {
        TestUser sender = registerAndLogin("restsender");
        TestUser receiver = registerAndLogin("restreceiver");
        long room = makeConversation(sender, Set.of(receiver.id()));
        StompConnection connection = connect(receiver.token());
        BlockingQueue<MessageResponse> messages = subscribeTo(
                connection.session(), "/topic/conversation/" + room, MessageResponse.class);
        awaitSubscribers(room, 1);
        String content = "Đã nhận đơn hàng 📦";
        MessageResponse created = rest.post().uri("/api/v1/message?conversationId=" + room)
                .headers(headers -> headers.setBearerAuth(sender.token()))
                .body(new SendMessageRequest(content))
                .exchange().expectStatus().isEqualTo(HttpStatus.CREATED)
                .expectBody(MessageResponse.class).returnResult().getResponseBody();
        assertNotNull(created);
        MessageResponse delivered = messages.poll(5, TimeUnit.SECONDS);
        assertNotNull(delivered);
        assertEquals(created.id(), delivered.id());
        assertEquals(content, delivered.content());
        assertEquals(true, getMessageHistory(receiver, room).contains(content));
    }

    @Test
    void reactionsBelongToMembersAndDontGenerateChatMessages() {
        TestUser alice = registerAndLogin("alice");
        TestUser bob = registerAndLogin("bob");
        TestUser outsider = registerAndLogin("outsider");
        long room = makeConversation(alice, Set.of(bob.id()));
        MessageResponse sent = rest.post().uri("/api/v1/message?conversationId=" + room)
                .headers(h -> h.setBearerAuth(alice.token()))
                .body(new SendMessageRequest("hello")).exchange().expectStatus().isCreated()
                .expectBody(MessageResponse.class).returnResult().getResponseBody();
        String path = "/api/v1/message/" + sent.id() + "/reaction";
        rest.put().uri(path).headers(h -> h.setBearerAuth(outsider.token()))
                .body(java.util.Map.of("emoji", "👍")).exchange().expectStatus().isNotFound();
        rest.put().uri(path).headers(h -> h.setBearerAuth(bob.token()))
                .body(java.util.Map.of("emoji", "invalid")).exchange().expectStatus().isBadRequest();
        rest.put().uri(path).headers(h -> h.setBearerAuth(bob.token()))
                .body(java.util.Map.of("emoji", "👍")).exchange().expectStatus().isOk();
        rest.get().uri("/api/v1/message?conversationId=" + room).headers(h -> h.setBearerAuth(alice.token()))
                .exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.content.length()").isEqualTo(1)
                .jsonPath("$.content[0].reactions['" + bob.id() + "']").isEqualTo("👍");
        rest.put().uri(path).headers(h -> h.setBearerAuth(bob.token()))
                .body(java.util.Map.of()).exchange().expectStatus().isOk().expectBody().jsonPath("$.reactions").isEmpty();
    }

    @Test
    void nonMemberSubscriptionIsRejectedWithErrorFrame() throws Exception {
        TestUser alice = registerAndLogin("alice");
        TestUser bob = registerAndLogin("bob");
        long conversationId = makeConversation(alice, Set.of()); // bob is not a member

        StompConnection bobConnection = connect(bob.token());
        bobConnection.session().subscribe("/topic/conversation/" + conversationId, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return String.class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                // never expected
            }
        });

        String errorHeader = bobConnection.errors().poll(5, TimeUnit.SECONDS);
        assertNotNull(errorHeader, "ERROR frame must arrive for a non-member SUBSCRIBE");
        assertEquals(true, errorHeader.contains("not a member"));
    }

    @Test
    void nonMemberSendIsRejectedWith403OnTheErrorQueue() throws Exception {
        TestUser alice = registerAndLogin("alice");
        TestUser bob = registerAndLogin("bob");
        long conversationId = makeConversation(alice, Set.of());

        StompConnection bobConnection = connect(bob.token());
        BlockingQueue<WsError> errorQueue =
                subscribeTo(bobConnection.session(), "/user/queue/errors", WsError.class);

        bobConnection.session().send("/app/chat/" + conversationId,
                new SendMessageRequest("sneaky message"));

        WsError error = errorQueue.poll(5, TimeUnit.SECONDS);
        assertNotNull(error, "Bob's error queue must receive the rejection");
        assertEquals(403, error.status());
    }

    @Test
    void nonMemberTypingSignalIsRejectedWith403() throws Exception {
        TestUser alice = registerAndLogin("alice");
        TestUser bob = registerAndLogin("bob");
        long conversationId = makeConversation(alice, Set.of());

        StompConnection bobConnection = connect(bob.token());
        BlockingQueue<WsError> errorQueue =
                subscribeTo(bobConnection.session(), "/user/queue/errors", WsError.class);

        bobConnection.session().send("/app/typing/" + conversationId, "");

        WsError error = errorQueue.poll(5, TimeUnit.SECONDS);
        assertNotNull(error);
        assertEquals(403, error.status());
    }

    @Test
    void typingSignalReachesOtherMembers() throws Exception {
        TestUser alice = registerAndLogin("alice");
        TestUser bob = registerAndLogin("bob");
        long conversationId = makeConversation(alice, Set.of(bob.id()));

        StompConnection bobConnection = connect(bob.token());
        BlockingQueue<TypingSignal> bobQueue =
                subscribeTo(bobConnection.session(), "/topic/conversation/" + conversationId, TypingSignal.class);

        StompConnection aliceConnection = connect(alice.token());
        awaitSubscribers(conversationId, 1);
        aliceConnection.session().send("/app/typing/" + conversationId, "");

        TypingSignal typing = bobQueue.poll(5, TimeUnit.SECONDS);
        assertNotNull(typing, "Bob must receive the typing signal within 5s");
        assertEquals(alice.id(), typing.userId());
    }

    @Test
    void blankMessageIsRejectedWith400OnTheErrorQueue() throws Exception {
        TestUser bob = registerAndLogin("bob");
        long conversationId = makeConversation(bob, Set.of());

        StompConnection bobConnection = connect(bob.token());
        BlockingQueue<WsError> errorQueue =
                subscribeTo(bobConnection.session(), "/user/queue/errors", WsError.class);

        bobConnection.session().send("/app/chat/" + conversationId, new SendMessageRequest("   "));

        WsError error = errorQueue.poll(5, TimeUnit.SECONDS);
        assertNotNull(error);
        assertEquals(400, error.status());
    }

    @Test
    void removedMemberSocketIsForceClosedImmediately() throws Exception {
        TestUser alice = registerAndLogin("alice");
        TestUser bob = registerAndLogin("bob");
        long conversationId = makeConversation(alice, Set.of(bob.id()));

        StompConnection bobConnection = connect(bob.token());
        BlockingQueue<MessageResponse> bobQueue =
                subscribeTo(bobConnection.session(), "/topic/conversation/" + conversationId, MessageResponse.class);
        assertNotNull(bobQueue, "Bob is subscribed before revocation");

        awaitSubscribers(conversationId, 1);
        // Alice revokes Bob's membership while his socket is live.
        rest.delete().uri("/api/v1/conversation-member/" + bob.id() + "?conversationId=" + conversationId)
                .headers(headers -> headers.setBearerAuth(alice.token()))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.NO_CONTENT);

        // Force-close must tear the socket (and with it the stale subscription) down now —
        // heartbeats would otherwise keep it delivering for arbitrarily long.
        awaitSessionClose(bobConnection.session());
    }

    @Test
    void deletedAccountSocketIsForceClosedImmediately() throws Exception {
        TestUser bob = registerAndLogin("bob");
        StompConnection bobConnection = connect(bob.token());

        // Bob deletes his own account while his socket is live.
        rest.delete().uri("/api/v1/user/me")
                .headers(headers -> headers.setBearerAuth(bob.token()))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.NO_CONTENT);

        awaitSessionClose(bobConnection.session());
    }

    /** Polls until the remote close is observed on the client session (≤5s). */
    private void awaitSessionClose(StompSession session) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (session.isConnected() && System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }
        assertEquals(false, session.isConnected(), "The session must have been closed by revocation");
    }

    @Test
    void presenceBroadcastsOnlineOnConnectAndOfflineOnLastSessionClose() throws Exception {
        TestUser alice = registerAndLogin("alice");
        TestUser bob = registerAndLogin("bob");

        StompConnection aliceConnection = connect(alice.token());
        BlockingQueue<PresenceSignal> presenceQueue =
                subscribeTo(aliceConnection.session(), "/topic/presence", PresenceSignal.class);

        // Guard against cross-socket reordering: make sure Alice's SUBSCRIBE reached the
        // broker before Bob's CONNECT can broadcast.
        Thread.sleep(300);

        StompConnection bobConnection = connect(bob.token());
        PresenceSignal online = presenceQueue.poll(5, TimeUnit.SECONDS);
        assertNotNull(online, "Alice must see Bob come online");
        assertEquals(bob.id(), online.userId());
        assertEquals(true, online.online());

        bobConnection.session().disconnect();
        PresenceSignal offline = presenceQueue.poll(5, TimeUnit.SECONDS);
        assertNotNull(offline, "Alice must see Bob go offline after his only session closes");
        assertEquals(bob.id(), offline.userId());
        assertEquals(false, offline.online());
    }
}
