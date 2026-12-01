package com.chatApp.cloudChat.repository;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.chatApp.cloudChat.model.Conversation;

@Repository
public interface ConversationRepo extends JpaRepository<Conversation, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Conversation c where c.id = :id")
    Optional<Conversation> lockById(@Param("id") Long id);

    @Query("select c from Conversation c where c.convoType = com.chatApp.cloudChat.model.ConversationType.DIRECT "
            + "and (select count(m) from ConversationMember m where m.conversation = c) = 2 "
            + "and exists (select m from ConversationMember m where m.conversation = c and m.user.id = :a) "
            + "and exists (select m from ConversationMember m where m.conversation = c and m.user.id = :b) order by c.id asc")
    java.util.List<Conversation> findDirectBetween(@Param("a") Long a, @Param("b") Long b);
    @Query("select c from Conversation c join ConversationMember m on m.conversation = c where m.user.id = :userId")
    Page<Conversation> findByMember(@Param("userId") Long userId, Pageable pageable);
}
