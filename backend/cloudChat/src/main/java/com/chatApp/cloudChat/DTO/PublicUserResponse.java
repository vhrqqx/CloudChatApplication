package com.chatApp.cloudChat.DTO;

import com.chatApp.cloudChat.model.User;

public record PublicUserResponse(Long id, String username) {
    public static PublicUserResponse from(User user) {
        return new PublicUserResponse(user.getId(), user.getUsername());
    }
}
