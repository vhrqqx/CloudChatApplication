package com.chatApp.cloudChat.websocket;

import java.security.Principal;

import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.handler.annotation.SendTo;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;

import com.chatApp.cloudChat.DTO.SendMessageRequest;
import com.chatApp.cloudChat.DTO.TypingSignal;
import com.chatApp.cloudChat.DTO.MessageResponse;
import com.chatApp.cloudChat.model.User;
import com.chatApp.cloudChat.repository.UsersRepo;
import com.chatApp.cloudChat.security.AppUserPrincipal;
import com.chatApp.cloudChat.security.RequestRateLimiter;
import com.chatApp.cloudChat.service.ConversationMemberService;
import com.chatApp.cloudChat.service.MessageService;

import jakarta.validation.Valid;

/**
 * STOMP controllers dispatch by destination, not by URL — hence {@code @Controller}, not
 * {@code @RestController}.
 *
 * <p>Writes go through the same {@link MessageService} the REST controller uses: one
 * persistence path, one authorization path.
 */
@Controller
public class ChatController {

    private static final int MESSAGE_SEND_LIMIT_PER_MIN = 60;
    private static final int TYPING_LIMIT_PER_MIN = 30;

    private final MessageService messageService;
    private final ConversationMemberService memberService;
    private final SimpMessagingTemplate messagingTemplate;
    private final UsersRepo usersRepo;
    private final RequestRateLimiter rateLimiter;

    /**
     * Constructs the STOMP chat controller with messaging, membership, user lookup, and rate limiting.
     */
    public ChatController(MessageService messageService,
                          ConversationMemberService memberService,
                          SimpMessagingTemplate messagingTemplate,
                          UsersRepo usersRepo,
                          RequestRateLimiter rateLimiter) {
        this.messageService = messageService;
        this.memberService = memberService;
        this.messagingTemplate = messagingTemplate;
        this.usersRepo = usersRepo;
        this.rateLimiter = rateLimiter;
    }

    /**
     * {@code @SendTo} expands the {@code {conversationId}} template from the
     * {@code @DestinationVariable} values, so the message lands exactly on
     * {@code /topic/conversation/<id>} with no manual template plumbing.
     *
     * <p>Enforces the shared per-user message rate limit before persisting and broadcasting.
     */
    @MessageMapping("/chat/{conversationId}")
    @SendTo("/topic/conversation/{conversationId}")
    public MessageResponse send(@DestinationVariable Long conversationId,
                                @Valid @Payload SendMessageRequest request,
                                Principal principal) {
        Long userId = StompUsers.userOf(principal).getId();
        rateLimiter.check("msg:u:" + userId, MESSAGE_SEND_LIMIT_PER_MIN);
        return messageService.sendMessage(conversationId, userId, request);
    }

    /**
     * Broadcasts a typing indicator to a conversation after rate-limiting and verifying active membership.
     * Checks the rate limit before hitting the database so typing floods cannot exhaust DB connections.
     */
    @MessageMapping("/typing/{conversationId}")
    public void typing(@DestinationVariable Long conversationId, Principal principal) {
        AppUserPrincipal sessionUser = StompUsers.userOf(principal);
        rateLimiter.check("ws:typing:u:" + sessionUser.getId(), TYPING_LIMIT_PER_MIN);
        User user = usersRepo.findByIdAndIsDeletedFalse(sessionUser.getId())
                .orElseThrow(() -> new AccessDeniedException("Tài khoản này đã bị xóa."));
        if (!memberService.isMember(conversationId, sessionUser.getId())) {
            throw new AccessDeniedException("You are not a member of conversation " + conversationId);
        }
        messagingTemplate.convertAndSend("/topic/conversation/" + conversationId,
                new TypingSignal(user.getId(), user.getUsername()));
    }
}
