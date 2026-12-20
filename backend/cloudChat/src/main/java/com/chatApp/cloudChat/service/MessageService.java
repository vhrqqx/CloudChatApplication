package com.chatApp.cloudChat.service;

import com.chatApp.cloudChat.DTO.SendMessageRequest;
import com.chatApp.cloudChat.event.ReactionEvent;
import java.util.Set;
import com.chatApp.cloudChat.exception.ConversationNotFoundException;
import com.chatApp.cloudChat.exception.UserNotFoundException;
import com.chatApp.cloudChat.model.Conversation;
import com.chatApp.cloudChat.model.MessageType;
import com.chatApp.cloudChat.model.User;
import com.chatApp.cloudChat.repository.ConversationRepo;
import com.chatApp.cloudChat.repository.UsersRepo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chatApp.cloudChat.DTO.MessageResponse;
import com.chatApp.cloudChat.DTO.UpdateMessageRequest;
import com.chatApp.cloudChat.exception.MessageNotFoundException;
import com.chatApp.cloudChat.model.Message;
import com.chatApp.cloudChat.repository.MessagesRepo;

@Service
public class MessageService {
    private static final Set<String> EMOJI = Set.of("❤️", "😂", "😮", "😢", "😡", "👍", "👎", "🎉", "🙏", "😍", "👏", "🔥");
    private final AccountPolicyService accountPolicies;
    private final MessagesRepo messagesRepo;
    private final ConversationRepo conversationRepo;
    private final ConversationMemberService conversationMemberService;
    private final UsersRepo usersRepo;
    private final ConversationPurgeService purgeService;
    private final org.springframework.context.ApplicationEventPublisher eventPublisher;
    public MessageService(MessagesRepo messagesRepo, ConversationRepo conversationRepo, ConversationMemberService conversationMemberService, UsersRepo usersRepo, ConversationPurgeService purgeService, org.springframework.context.ApplicationEventPublisher eventPublisher, AccountPolicyService accountPolicies) {
        this.messagesRepo = messagesRepo;
        this.accountPolicies = accountPolicies;
        this.conversationRepo = conversationRepo;
        this.conversationMemberService = conversationMemberService;
        this.usersRepo = usersRepo;
        this.purgeService = purgeService;
        this.eventPublisher = eventPublisher;
    }
    @Transactional(readOnly = true)
    public MessageResponse findByMessageId(Long id, Long conversationId, Long userId) {
        if (!conversationMemberService.isMember(conversationId, userId)) throw new AccessDeniedException("Bạn không có quyền làm việc này!");
        Message message = messagesRepo.findByIdAndConversation_Id(id, conversationId).orElseThrow(() -> new MessageNotFoundException("Tin nhắn không tồn tại!"));
        return MessageResponse.from(message);
    }
    @Transactional
    public MessageResponse sendMessage(Long conversationId, Long senderId, SendMessageRequest request) {
        accountPolicies.requireConversationAllowed(conversationId, senderId);
        if (!conversationMemberService.isMember(conversationId, senderId)) throw new AccessDeniedException("Bạn không phải là thành viên của cuộc trò chuyện này!");
        Conversation conversation = conversationRepo.findById(conversationId).orElseThrow(() -> new ConversationNotFoundException("Không tìm thấy cuộc hội thoại " + conversationId));
        User sender = usersRepo.findByIdAndIsDeletedFalse(senderId).orElseThrow(() -> new UserNotFoundException("Không tìm thấy người dùng + " + senderId));
        Message message = new Message(conversation, sender, request.messageContent(), MessageType.TEXT);
        // Both REST and STOMP deliver exactly once via the after-commit relay.
        MessageResponse saved = MessageResponse.from(messagesRepo.save(message));
        eventPublisher.publishEvent(new com.chatApp.cloudChat.event.NebulaMessageEvent(conversationId, saved));
        return saved;
    }
    @Transactional
    public ReactionEvent react(Long messageId, Long userId, String emoji) {
        if (emoji != null && !EMOJI.contains(emoji)) throw new IllegalArgumentException("Cảm xúc không hợp lệ.");
        Message message = messagesRepo.findLockedById(messageId)
                .orElseThrow(() -> new MessageNotFoundException("Không tìm thấy tin nhắn."));
        Long room = message.getConversationId();
        if (message.isDeleted() || !conversationMemberService.isMember(room, userId)) {
            throw new MessageNotFoundException("Không tìm thấy tin nhắn.");
        }
        accountPolicies.requireConversationAllowed(room, userId);
        message.setReaction(userId, emoji);
        messagesRepo.flush();
        ReactionEvent event = new ReactionEvent(room, messageId, message.getReactions(), message.getRowVersion());
        eventPublisher.publishEvent(event);
        return event;
    }

    private static final String POLL = "[POLL_V1]:";
    private static final tools.jackson.databind.json.JsonMapper JSON = new tools.jackson.databind.json.JsonMapper();

    // Serialize changes to the canonical poll row. Never trust a client's full vote map.
    @Transactional
    public MessageResponse vote(Long messageId, Long userId, Integer option) {
        Message message = messagesRepo.findLockedById(messageId)
                .orElseThrow(() -> new MessageNotFoundException("Không tìm thấy bình chọn."));
        Long room = message.getConversationId();
        if (message.isDeleted() || !conversationMemberService.isMember(room, userId))
            throw new MessageNotFoundException("Không tìm thấy bình chọn.");
        accountPolicies.requireConversationAllowed(room, userId);
        String content = message.getContent();
        if (content == null || !content.startsWith(POLL)) throw new IllegalArgumentException("Không phải bình chọn.");
        var poll = JSON.readValue(content.substring(POLL.length()), tools.jackson.databind.node.ObjectNode.class);
        if (option == null || option < 0 || !poll.path("options").isArray() || option >= poll.path("options").size())
            throw new IllegalArgumentException("Phương án không hợp lệ.");
        if (poll.hasNonNull("deadline") && !java.time.Instant.parse(poll.get("deadline").asString()).isAfter(java.time.Instant.now()))
            throw new IllegalArgumentException("Đã hết hạn bình chọn.");
        var votes = poll.withObjectProperty("votes");
        int capacity = poll.path("capacity").asInt(0);
        if (capacity > 0 && option == 0 && "rsvp".equals(poll.path("kind").asString())
                && votes.path(userId.toString()).asInt(-1) != 0) {
            int count = 0;
            for (var vote : votes) if (vote.asInt(-1) == 0) count++;
            if (count >= capacity) throw new IllegalArgumentException("Đã hết chỗ tham gia.");
        }
        votes.put(userId.toString(), option.intValue());
        poll.put("rev", poll.path("rev").asInt(0) + 1);
        String next = POLL + JSON.writeValueAsString(poll);
        if (next.length() > 2000) throw new IllegalArgumentException("Bình chọn đã đạt giới hạn dữ liệu.");
        message.setContent(next);
        return broadcastChange(message);
    }

    private MessageResponse broadcastChange(Message message) {
        messagesRepo.flush();
        MessageResponse updated = MessageResponse.from(message);
        eventPublisher.publishEvent(new com.chatApp.cloudChat.event.MessageChanged(updated));
        return updated;
    }

    @Transactional
    public MessageResponse editMessage(Long messageId, Long currentUserId, UpdateMessageRequest request) {
        Message message = messagesRepo.findById(messageId).orElseThrow(() -> new MessageNotFoundException("Không tìm thấy tin nhắn với mã" + messageId));
        // Non-members get the same 404 as an unknown message id so the route carries no
        // existence oracle; membership alone only narrows the response space.
        if (!conversationMemberService.isMember(message.getConversationId(), currentUserId)) throw new MessageNotFoundException("Không tìm thấy tin nhắn với mã" + messageId);
        if (!message.getSenderId().equals(currentUserId)) throw new AccessDeniedException("Bạn chỉ có thể sửa tin nhắn của chính mình!");
        if (message.getMessageType() == MessageType.ATTACHMENT) throw new IllegalArgumentException("Bạn không thể chỉnh sửa tin nhắn đính kèm tệp");
        if (message.isDeleted()) throw new IllegalStateException("Tin nhắn đã bị thu hồi.");
        if (message.getContent().startsWith(POLL)) throw new IllegalArgumentException("Không thể sửa bình chọn như tin nhắn.");
        message.setContent(request.content());
        message.markEdited();
        return broadcastChange(message);
    }
    @Transactional
    public void deleteByMessageId(Long messageId, Long currentUserId) {
        Message message = messagesRepo.findById(messageId).orElseThrow(() -> new MessageNotFoundException("Không tìm thấy tin nhắn với mã " + messageId));
        // Membership gate (parity with editMessage) before the sender/admin split, and a
        // non-member sees the same 404 as an unknown id — no existence probe.
        if (!conversationMemberService.isMember(message.getConversationId(), currentUserId)) throw new MessageNotFoundException("Không tìm thấy tin nhắn với mã " + messageId);
        boolean isSender = message.getSenderId().equals(currentUserId);
        boolean isAdmin = conversationMemberService.isAdmin(message.getConversationId(), currentUserId);
        if (!isSender && !isAdmin) throw new AccessDeniedException("Bạn không có quyền để làm điều này!");
        if (message.isDeleted()) return;
        User deleter = usersRepo.findById(currentUserId).orElseThrow(() -> new UserNotFoundException("Không tìm thấy người dùng."));
        // Keep a tombstone in history for every participant, while removing content and
        // attachment rows/objects so the deleted message cannot be recovered from the UI.
        // Capture storage keys before markDeleted clears the attachment association.
        purgeService.purgeMessageAttachments(message);
        message.markDeleted(currentUserId, deleter.getUsername());

        eventPublisher.publishEvent(new com.chatApp.cloudChat.event.MessageDeletedEvent(
                message.getConversationId(), messageId, currentUserId));
    }
    @Transactional(readOnly = true)
    public Page<MessageResponse> getMessageByConversation(Long conversationId, Long currentUserId, Pageable pageable) {
        if (!conversationMemberService.isMember(conversationId, currentUserId)) throw new AccessDeniedException("Bạn không có quyền xem tin nhắn của cuộc trò chuyện này!");
        return messagesRepo.findByConversation_IdOrderByCreatedAtDesc(conversationId, pageable).map(MessageResponse::from);
    }
}
