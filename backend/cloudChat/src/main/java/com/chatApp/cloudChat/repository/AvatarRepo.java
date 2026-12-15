package com.chatApp.cloudChat.repository;

import com.chatApp.cloudChat.model.UserAvatar;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AvatarRepo extends JpaRepository<UserAvatar, Long> {}
