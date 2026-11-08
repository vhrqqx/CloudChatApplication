package com.chatApp.cloudChat.DTO;

import com.chatApp.cloudChat.model.ConversationType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

<<<<<<< HEAD
public record CreateConversationRequest(@NotNull ConversationType conversationType, @NotNull @Size(max = 50) Set<Long> memberId) {}
=======
public record CreateConversationRequest(@NotNull ConversationType conversationType, @NotNull @Size(max = 50) Set<Long> memberId, @Size(max = 20) String title) {
    public CreateConversationRequest(ConversationType conversationType, Set<Long> memberId) {
        this(conversationType, memberId, null);
    }
}

>>>>>>> a6fa096344d801b8df459f3a0907d9d7032769bb
