package com.chatApp.cloudChat.service;

import com.chatApp.cloudChat.DTO.AttachmentDownload;
import com.chatApp.cloudChat.DTO.AttachmentResponse;
import com.chatApp.cloudChat.DTO.MessageResponse;
import com.chatApp.cloudChat.event.NebulaMessageEvent;
import com.chatApp.cloudChat.exception.AttachmentNotFoundException;
import com.chatApp.cloudChat.exception.ConversationNotFoundException;
import com.chatApp.cloudChat.exception.ExceededFileSizeException;
import com.chatApp.cloudChat.exception.UserNotFoundException;
import com.chatApp.cloudChat.model.*;
import com.chatApp.cloudChat.repository.AttachmentRepo;
import com.chatApp.cloudChat.repository.ConversationRepo;
import com.chatApp.cloudChat.repository.MessagesRepo;
import com.chatApp.cloudChat.repository.UsersRepo;
import com.chatApp.cloudChat.service.storage.FileStorage;
import org.apache.tika.Tika;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.metadata.TikaCoreProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;


@Service
public class AttachmentService {
    private static final Map<String, Set<String>> ALLOWED_MIME_TYPES = Map.ofEntries(
            Map.entry("image/jpeg", Set.of("jpg", "jpeg")),
            Map.entry("image/png", Set.of("png")),
            Map.entry("image/gif", Set.of("gif")),
            Map.entry("image/webp", Set.of("webp")),
            Map.entry("image/bmp", Set.of("bmp")),
            Map.entry("image/x-ms-bmp", Set.of("bmp")),
            Map.entry("application/pdf", Set.of("pdf")),
            Map.entry("text/plain", Set.of("txt")),
            Map.entry("text/csv", Set.of("csv")),
            Map.entry("application/zip", Set.of("zip")),
            Map.entry("application/msword", Set.of("doc")),
            Map.entry("application/vnd.ms-excel", Set.of("xls")),
            Map.entry("application/vnd.openxmlformats-officedocument.wordprocessingml.document", Set.of("docx")),
            Map.entry("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", Set.of("xlsx")),
            // Tika can identify the recording container without distinguishing audio from video.
            Map.entry("audio/webm", Set.of("webm")),
            Map.entry("video/webm", Set.of("webm")),
            Map.entry("audio/ogg", Set.of("ogg", "oga")),
            Map.entry("application/ogg", Set.of("ogg", "oga")),
            Map.entry("audio/mp4", Set.of("m4a", "mp4")),
            Map.entry("video/mp4", Set.of("m4a", "mp4"))
    );
    private final AccountPolicyService accountPolicies;
    private static final long MAX_FILE_SIZE = 50L * 1024 * 1024;
    private final AttachmentRepo attachmentRepo;
    private final ConversationMemberService memberService;
    private final Tika tika;
    private final FileStorage fileStorage;
    private final ConversationPurgeService purgeService;

    private final ConversationRepo conversationRepo;
    private final UsersRepo usersRepo;
    private final MessagesRepo messagesRepo;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Spring constructor injecting storage, repositories, policies, and the post-commit event publisher.
     */
    @Autowired
    public AttachmentService(AttachmentRepo attachmentRepo, ConversationMemberService memberService, Tika tika, FileStorage fileStorage, ConversationRepo conversationRepo, UsersRepo usersRepo, MessagesRepo messagesRepo, ConversationPurgeService purgeService, AccountPolicyService accountPolicies, ApplicationEventPublisher eventPublisher) {
        this.attachmentRepo = attachmentRepo;
        this.accountPolicies = accountPolicies;
        this.memberService = memberService;
        this.tika = tika;
        this.fileStorage = fileStorage;
        this.conversationRepo = conversationRepo;
        this.usersRepo = usersRepo;
        this.messagesRepo = messagesRepo;
        this.purgeService = purgeService;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Convenience constructor for unit tests that do not observe broadcast events.
     */
    public AttachmentService(AttachmentRepo attachmentRepo, ConversationMemberService memberService, Tika tika, FileStorage fileStorage, ConversationRepo conversationRepo, UsersRepo usersRepo, MessagesRepo messagesRepo, ConversationPurgeService purgeService, AccountPolicyService accountPolicies) {
        this(attachmentRepo, memberService, tika, fileStorage, conversationRepo, usersRepo, messagesRepo, purgeService, accountPolicies, event -> {});
    }

    @Transactional(readOnly = true)
    public AttachmentResponse findByAttachmentId(Long attachmentId, Long userId) {
        Attachment attachment = attachmentRepo.findById(attachmentId).orElseThrow(() -> new AttachmentNotFoundException("Không tìm thấy tệp với mã " + attachmentId));
        Long conversationId = attachment.getMessage().getConversationId();
        if (!memberService.isMember(conversationId, userId)) throw new AccessDeniedException("Bạn không có quyền làm việc này!");
        return AttachmentResponse.from(attachment);
    }

    @Transactional(readOnly = true)
    public AttachmentDownload download(Long attachmentId, Long userId) {
        Attachment attachment = attachmentRepo.findById(attachmentId).orElseThrow(() -> new AttachmentNotFoundException("Không tìm thấy tệp với mã " + attachmentId));
        Long conversationId = attachment.getMessage().getConversationId();
        if (!memberService.isMember(conversationId, userId)) throw new AccessDeniedException("Bạn không có quyền tải tệp này!");

        return new AttachmentDownload(
                attachment.getFilename(),
                allowedType(attachment.getContentType(), attachment.getFilename())
                        ? attachment.getContentType() : "application/octet-stream",
                attachment.getSize(),
                fileStorage.load(attachment.getObjectKey()));
    }

    @Transactional
    public AttachmentResponse sendAttachment(Long conversationId, Long senderId, MultipartFile file) {
        return sendAttachment(conversationId, senderId, file, null, false);
    }

    @Transactional
    public AttachmentResponse sendAttachment(Long conversationId, Long senderId, MultipartFile file,
                                             Long replyTo, boolean forwarded) {
        accountPolicies.requireConversationAllowed(conversationId, senderId);
        if (!memberService.isMember(conversationId, senderId)) throw new AccessDeniedException("Bạn không phải là thành viên của cuộc trò chuyện này!");
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("Tệp đính kèm không được để trống.");
        if (file.getSize() > MAX_FILE_SIZE) throw new ExceededFileSizeException("Mỗi tệp được phép tối đa 50 MB.");
        // Sử dụng Tika để trích xuất content type của file có an toàn hay không
        String originalFileName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "unknown";
        String detectedContentType = detectAndValidateMimeType(file, originalFileName);
        String safeName = StringUtils.cleanPath(originalFileName).replaceAll("[^A-Za-z0-9._-]", "_");
        String objectKey = "attachments/" + UUID.randomUUID() + "-" + safeName;
        Conversation conversation = conversationRepo.findById(conversationId).orElseThrow(() -> new ConversationNotFoundException("Không tìm thấy cuộc hội thoại " + conversationId));
        User sender = usersRepo.locked(senderId).orElseThrow(() -> new UserNotFoundException("Không tìm thấy người dùng " + senderId));
        if (attachmentRepo.storedBytes(senderId) > 1024L * 1024 * 1024 - file.getSize()) {
            throw new ExceededFileSizeException("Bạn đã dùng hết dung lượng lưu trữ tệp.");
        }

        String content = "[File:" + originalFileName + "]";
        if (replyTo != null) {
            Message original = messagesRepo.findByIdAndConversation_Id(replyTo, conversationId)
                    .filter(m -> !m.isDeleted()).orElseThrow(() -> new IllegalArgumentException("Tin gốc đã được thu hồi."));
            String name = original.getSender().getUsername().replaceAll("[|\\]\\r\\n]", " ");
            content = "[Reply to: " + replyTo + " | " + name + "]: [Tin nhắn]\n" + content;
        }
        fileStorage.store(file, objectKey, detectedContentType);
        try {
            // Tạo message và Attachment mới
            Message message = new Message(conversation, sender, content, MessageType.ATTACHMENT);
            if (forwarded) message.markForwarded();
            Message savedMessage = messagesRepo.save(message);
            Attachment attachment = new Attachment(savedMessage, originalFileName, file.getSize(), detectedContentType, objectKey);
            Attachment saved = attachmentRepo.save(attachment);
            Attachment persisted = saved != null ? saved : attachment;
            savedMessage.addAttachment(persisted);
            eventPublisher.publishEvent(new NebulaMessageEvent(conversationId, MessageResponse.from(savedMessage)));
            return AttachmentResponse.from(persisted);
        } catch (RuntimeException e) {
            try {
                fileStorage.delete(objectKey);
            } catch (RuntimeException cleanupFailure) {
                e.addSuppressed(cleanupFailure);
            }
            throw e;
        }
    }

    @Transactional
    public void deleteById(Long id, Long conversationId, Long currentUserId) {
        Attachment attachment = attachmentRepo.findById(id).orElseThrow(() -> new AttachmentNotFoundException("Không tìm thấy tệp " + id));
        Message message = attachment.getMessage();
        Long currentConversationId = message.getConversationId();
        if (!currentConversationId.equals(conversationId)) throw new IllegalArgumentException("Tệp không thuộc cuộc hội thoại hiện tại!");
        if (!memberService.isMember(conversationId, currentUserId)) {
            throw new AttachmentNotFoundException("Không tìm thấy tệp " + id);
        }
        boolean isSender = message.getSenderId().equals(currentUserId);
        boolean isAdmin = memberService.isAdmin(conversationId, currentUserId);
        if (!isAdmin && !isSender) throw new AccessDeniedException("Bạn không có quyền làm điều này!");

        String objectKey = attachment.getObjectKey();
        attachmentRepo.delete(attachment);
        if (objectKey != null) {
            purgeService.deleteStoredObjectsAfterCommit(List.of(objectKey));
        }
    }

    private String detectAndValidateMimeType(MultipartFile file, String filename) {
        // Detect from bytes. Multipart Content-Type and filename are supplied by the client.
        try (InputStream input = new BufferedInputStream(file.getInputStream())) {
            String detectedType = tika.detect(input);
            if ("application/x-matroska".equals(detectedType) || "video/quicktime".equals(detectedType)) {
                // Container signatures can be generic. Let Tika refine only these media types.
                Metadata hint = new Metadata();
                hint.set(TikaCoreProperties.RESOURCE_NAME_KEY, filename);
                detectedType = tika.detect(input, hint);
            }
            detectedType = DocumentTypes.refine(file, filename, detectedType);
            if (!allowedType(detectedType, filename)) {
                throw new IllegalArgumentException("Định dạng tệp không được phép.");
            }
            return detectedType;
        } catch (IOException e) {
            throw new IllegalArgumentException("Không đọc được định dạng tệp.");
        }
    }

    private static boolean allowedType(String mimeType, String filename) {
        if (mimeType == null || filename == null) {
            return false;
        }
        int dot = filename.lastIndexOf('.');
        return dot >= 0 && ALLOWED_MIME_TYPES.getOrDefault(mimeType, Set.of())
                .contains(filename.substring(dot + 1).toLowerCase(Locale.ROOT));
    }
}
