package com.chatApp.cloudChat.repository;

import com.chatApp.cloudChat.model.Attachment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface AttachmentRepo extends JpaRepository<Attachment, Long> {
    @org.springframework.data.jpa.repository.Query("select coalesce(sum(a.size), 0) from Attachment a where a.message.sender.id = :sender")
    long storedBytes(@org.springframework.data.repository.query.Param("sender") Long sender);
}
