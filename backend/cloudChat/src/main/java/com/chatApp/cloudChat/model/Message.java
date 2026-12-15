package com.chatApp.cloudChat.model;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Entity
@Table(name = "messages", indexes = {
    @Index(name = "idx_of_message_conversation_created", columnList = "conversation_id, created_at")
})
public class Message {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version
    @Column(nullable = false, columnDefinition = "bigint default 0")
    private long rowVersion;
    @Column(length = 2000)
    private String content;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id")
    private Conversation conversation;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_id")
    private User sender;
    @OneToMany(mappedBy = "message", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Attachment> attachments = new ArrayList<>();
    @ElementCollection
    @CollectionTable(name = "message_reactions", joinColumns = @JoinColumn(name = "message_id"))
    @MapKeyColumn(name = "user_id")
    @Column(name = "emoji", nullable = false, length = 16)
    @org.hibernate.annotations.BatchSize(size = 50)
    private Map<Long, String> reactions = new HashMap<>();
    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MessageType messageType;
    @Column(nullable = false)
    private boolean deleted = false;
    private Instant editedAt;
    private Boolean forwarded;
    public Instant getEditedAt() { return editedAt; }
    public void markEdited() { editedAt = Instant.now(); }
    public boolean isForwarded() { return Boolean.TRUE.equals(forwarded); }
    public void markForwarded() { forwarded = true; }
    private Long deletedById;
    @Column(length = 80)
    private String deletedByName;

    protected Message() {}

    public Message(Conversation conversation, User sender, String content, MessageType messageType) {
        this.conversation = conversation;
        this.sender = sender;
        this.content = content;
        this.messageType = messageType;
    }

    public void addAttachment(Attachment attachment) {
        attachments.add(attachment);
    }

    public Map<Long, String> getReactions() { return Map.copyOf(reactions); }
    public long getRowVersion() { return rowVersion; }

    public void setReaction(Long userId, String emoji) {
        if (emoji == null) reactions.remove(userId);
        else reactions.put(userId, emoji);
    }

    public void markDeleted(Long userId, String username) {
        reactions.clear();
        this.deleted = true;
        this.deletedById = userId;
        this.deletedByName = username;
        this.content = null;
        this.attachments.clear();
    }
    public boolean isDeleted() { return deleted; }
    public Long getDeletedById() { return deletedById; }
    public String getDeletedByName() { return deletedByName; }

    public Long getMessageId() {
        return id;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public Conversation getConversation() {
        return conversation;
    }

    public void setConversation(Conversation conversation) {
        this.conversation = conversation;
    }

    public Long getConversationId() {
        return conversation != null ? conversation.getConversationId() : null;
    }

    public User getSender() {
        return sender;
    }

    public void setSender(User sender) {
        this.sender = sender;
    }

    public Long getSenderId() {
        return sender != null ? sender.getId() : null;
    }

    public List<Attachment> getAttachments() {
        return attachments;
    }

    public void setAttachments(List<Attachment> attachments) {
        this.attachments = attachments;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public MessageType getMessageType() {
        return messageType;
    }

    public void setMessageType(MessageType messageType) {
        this.messageType = messageType;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Message other)) return false;
        return id != null && id.equals(other.getMessageId());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
