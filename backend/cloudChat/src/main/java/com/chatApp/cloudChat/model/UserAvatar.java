package com.chatApp.cloudChat.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "user_avatars")
public class UserAvatar {
    @Id
    private Long userId;

    @Column(nullable = false, length = 262144)
    private byte[] jpeg;

    protected UserAvatar() {}

    public UserAvatar(Long userId, byte[] jpeg) {
        this.userId = userId;
        this.jpeg = jpeg;
    }

    public Long getUserId() { return userId; }
    public byte[] getJpeg() { return jpeg; }
}
