package com.chatApp.cloudChat.DTO;

import java.time.Instant;
import java.util.Map;

import com.chatApp.cloudChat.model.Attachment;
import com.chatApp.cloudChat.model.Message;

public record MessageResponse(
        Long id,
        Long conversationId,
        Long senderId,
        String content,
        Instant createdAt,
        Long attachmentId,
        String filename,
        String contentType,
        Long size,
        String downloadUrl,
        boolean deleted,
        Long deletedById,
        String deletedByName,
        Map<Long, String> reactions,
        long version, Instant editedAt, boolean forwarded) {
    public static MessageResponse from(Message msg) {
        Attachment a = msg.isDeleted() ? null : msg.getAttachments().stream().findFirst().orElse(null);
        return new MessageResponse(msg.getMessageId(), msg.getConversationId(), msg.getSenderId(),
                msg.isDeleted() ? null : msg.getContent(), msg.getCreatedAt(),
                a == null ? null : a.getId(), a == null ? null : a.getFilename(),
                a == null ? null : a.getContentType(), a == null ? null : a.getSize(),
                a == null ? null : "/api/v1/attachment/" + a.getId() + "/download",
                msg.isDeleted(), msg.getDeletedById(), msg.getDeletedByName(),
                msg.isDeleted() ? Map.of() : msg.getReactions(), msg.getRowVersion(), msg.isDeleted() ? null : msg.getEditedAt(), msg.isForwarded());
    }
}
