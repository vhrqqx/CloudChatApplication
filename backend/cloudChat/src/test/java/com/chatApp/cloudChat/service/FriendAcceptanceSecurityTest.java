package com.chatApp.cloudChat.service;

import java.util.Optional;

import com.chatApp.cloudChat.model.AccountPolicy;
import com.chatApp.cloudChat.model.FriendRequest;
import com.chatApp.cloudChat.model.FriendStatus;
import com.chatApp.cloudChat.model.User;
import com.chatApp.cloudChat.repository.AccountPolicyRepo;
import com.chatApp.cloudChat.repository.ConversationMemberRepo;
import com.chatApp.cloudChat.repository.ConversationRepo;
import com.chatApp.cloudChat.repository.FriendRequestRepo;
import com.chatApp.cloudChat.repository.UsersRepo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FriendAcceptanceSecurityTest {
    private final AccountPolicyRepo blocks = mock(AccountPolicyRepo.class);
    private final FriendRequestRepo requests = mock(FriendRequestRepo.class);
    private final DirectConversationService direct = mock(DirectConversationService.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final UsersRepo users = mock(UsersRepo.class);
    private final ConversationMemberRepo members = mock(ConversationMemberRepo.class);
    private final FriendService service = new FriendService(requests, users, mock(ConversationRepo.class),
            members, events, direct, new AccountPolicyService(blocks, users, members));

    @ParameterizedTest
    @ValueSource(strings = {"1:2", "2:1"})
    void eitherDirectionOfBlockingPreventsAcceptance(String blockId) {
        FriendRequest request = pendingRequest();
        var policy = new AccountPolicy();
        policy.blocked = true;
        when(blocks.findById(blockId)).thenReturn(Optional.of(policy));

        assertThrows(AccessDeniedException.class, () -> service.accept(2L, 10L));

        assertEquals(FriendStatus.PENDING, request.getStatus());
        assertNull(request.getRespondedAt());
        verify(requests, never()).save(any());
        verifyNoInteractions(direct, events);
    }

    @Test
    void unblockedRecipientCanStillAccept() {
        FriendRequest request = pendingRequest();
        var conversation = new com.chatApp.cloudChat.model.Conversation(
                com.chatApp.cloudChat.model.ConversationType.DIRECT);
        conversation.setConversationId(20L);
        when(direct.getOrCreate(1L, 2L)).thenReturn(conversation);

        service.accept(2L, 10L);

        assertEquals(FriendStatus.ACCEPTED, request.getStatus());
        verify(requests).save(request);
        verify(direct).getOrCreate(1L, 2L);
    }

    private FriendRequest pendingRequest() {
        var sender = new User("sender", "sender@example.test", "dummy");
        sender.setId(1L);
        var receiver = new User("receiver", "receiver@example.test", "dummy");
        receiver.setId(2L);
        var request = new FriendRequest(sender, receiver, null);
        when(requests.findById(10L)).thenReturn(Optional.of(request));
        return request;
    }
}
