package com.chatApp.cloudChat.service;

import com.chatApp.cloudChat.exception.AttachmentNotFoundException;
import com.chatApp.cloudChat.model.*;
import com.chatApp.cloudChat.repository.*;
import com.chatApp.cloudChat.service.storage.FileStorage;
import org.apache.tika.Tika;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AttachmentLifecycleSecurityTest {
    private final AttachmentRepo attachments = mock(AttachmentRepo.class);
    private final ConversationMemberService members = mock(ConversationMemberService.class);
    private final MessagesRepo messages = mock(MessagesRepo.class);
    private final UsersRepo users = mock(UsersRepo.class);
    private final FileStorage storage = mock(FileStorage.class);
    private final ConversationPurgeService purge = new ConversationPurgeService(messages, storage, mock(NebulaService.class));

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"text/html", "image/svg+xml",
            "application/javascript", "application/x-msdownload", "application/octet-stream"})
    void rejectsDisallowedTypesBeforeWritingFileOrRows(String detectedType) throws Exception {
        var tika = mock(Tika.class);
        when(tika.detect(any(java.io.InputStream.class))).thenReturn(detectedType);
        when(members.isMember(10L, 1L)).thenReturn(true);
        var service = new AttachmentService(attachments, members, tika, storage,
                mock(ConversationRepo.class), users, messages, purge, mock(AccountPolicyService.class));
        var upload = new org.springframework.mock.web.MockMultipartFile(
                "file", "dummy.png", "image/png", new byte[] {1, 2, 3});

        assertThrows(IllegalArgumentException.class, () -> service.sendAttachment(10L, 1L, upload));
        verifyNoInteractions(storage, attachments, messages);
    }

    @Test
    void detectsPlainTextAndStoresItWithTheDetectedType() throws Exception {
        var room = NebulaSecurityTest.room(10L);
        var sender = NebulaSecurityTest.member(10L, 1L, MemberRole.MEMBER).getUser();
        var rooms = mock(ConversationRepo.class);
        when(rooms.findById(10L)).thenReturn(Optional.of(room));
        when(users.locked(1L)).thenReturn(Optional.of(sender));
        when(members.isMember(10L, 1L)).thenReturn(true);
        when(messages.save(any())).thenAnswer(call -> call.getArgument(0));
        var service = new AttachmentService(attachments, members, new Tika(), storage,
                rooms, users, messages, purge, mock(AccountPolicyService.class));
        var upload = new org.springframework.mock.web.MockMultipartFile(
                "file", "dummy.txt", "application/octet-stream", "Hello from a fixture.".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        service.sendAttachment(10L, 1L, upload);
        verify(storage).store(eq(upload), anyString(), eq("text/plain"));
    }

    @Test
    void legacyDisallowedAttachmentDownloadsAsBinaryWithNosniff() {
        var attachment = attachment();
        attachment.setFilename("dummy.svg");
        attachment.setContentType("image/svg+xml");
        when(attachments.findById(30L)).thenReturn(Optional.of(attachment));
        when(members.isMember(10L, 1L)).thenReturn(true);
        when(storage.load("attachments/dummy"))
                .thenReturn(new org.springframework.core.io.ByteArrayResource(new byte[] {1}));
        var controller = new com.chatApp.cloudChat.controller.AttachmentController(attachmentService());

        var response = controller.download(30L,
                new com.chatApp.cloudChat.security.AppUserPrincipal(attachment.getMessage().getSender()));
        assertEquals(org.springframework.http.MediaType.APPLICATION_OCTET_STREAM, response.getHeaders().getContentType());
        assertEquals("nosniff", response.getHeaders().getFirst("X-Content-Type-Options"));
        assertEquals("attachment", response.getHeaders().getContentDisposition().getType());
    }

    @Test
    void removedSenderCannotDeleteTheirAttachment() {
        var attachment = attachment();
        when(attachments.findById(30L)).thenReturn(Optional.of(attachment));

        assertThrows(AttachmentNotFoundException.class, () -> attachmentService().deleteById(30L, 10L, 1L));
        verify(attachments, never()).delete(any());
        verifyNoInteractions(storage);
    }

    @Test
    void currentSenderCanStillDeleteTheirAttachment() {
        var attachment = attachment();
        when(attachments.findById(30L)).thenReturn(Optional.of(attachment));
        when(members.isMember(10L, 1L)).thenReturn(true);

        attachmentService().deleteById(30L, 10L, 1L);
        verify(attachments).delete(attachment);
        verify(storage).delete("attachments/dummy");
    }

    @Test
    void recallCapturesObjectKeyAndDeletesBytesOnlyAfterCommit() {
        var attachment = attachment();
        var message = attachment.getMessage();
        when(messages.findById(40L)).thenReturn(Optional.of(message));
        when(members.isMember(10L, 1L)).thenReturn(true);
        when(users.findById(1L)).thenReturn(Optional.of(message.getSender()));
        TransactionSynchronizationManager.initSynchronization();
        try {
            messageService().deleteByMessageId(40L, 1L);
            assertTrue(message.isDeleted());
            assertTrue(message.getAttachments().isEmpty());
            assertNull(message.getContent());
            verifyNoInteractions(storage);
            var callbacks = TransactionSynchronizationManager.getSynchronizations();
            assertEquals(1, callbacks.size());
            callbacks.forEach(TransactionSynchronization::afterCommit);
            verify(storage).delete("attachments/dummy");
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void rollbackDoesNotDeleteAttachmentBytes() {
        var attachment = attachment();
        when(messages.findById(40L)).thenReturn(Optional.of(attachment.getMessage()));
        when(members.isMember(10L, 1L)).thenReturn(true);
        when(users.findById(1L)).thenReturn(Optional.of(attachment.getMessage().getSender()));
        TransactionSynchronizationManager.initSynchronization();
        try {
            messageService().deleteByMessageId(40L, 1L);
            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(callback -> callback.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
            verifyNoInteractions(storage);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void sendAttachmentPublishesConversationMessageWithAttachmentMetadata() throws Exception {
        var rooms = mock(ConversationRepo.class);
        var publisher = mock(ApplicationEventPublisher.class);
        var room = NebulaSecurityTest.room(10L);
        var sender = NebulaSecurityTest.member(10L, 1L, MemberRole.MEMBER).getUser();
        var file = new org.springframework.mock.web.MockMultipartFile("file", "photo.png", "image/png",
                new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});

        when(members.isMember(10L, 1L)).thenReturn(true);
        when(rooms.findById(10L)).thenReturn(Optional.of(room));
        when(users.locked(1L)).thenReturn(Optional.of(sender));
        when(attachments.storedBytes(1L)).thenReturn(0L);
        when(messages.save(any(Message.class))).thenAnswer(inv -> inv.getArgument(0));
        when(attachments.save(any(Attachment.class))).thenAnswer(inv -> {
            Attachment saved = inv.getArgument(0);
            saved.setId(99L);
            return saved;
        });

        var service = new AttachmentService(attachments, members, new Tika(), storage,
                rooms, users, messages, purge, mock(AccountPolicyService.class), publisher);
        service.sendAttachment(10L, 1L, file);

        var captor = org.mockito.ArgumentCaptor.forClass(com.chatApp.cloudChat.event.NebulaMessageEvent.class);
        verify(publisher).publishEvent(captor.capture());
        var event = captor.getValue();
        assertEquals(10L, event.conversationId());
        assertEquals(99L, event.message().attachmentId());
        assertEquals("photo.png", event.message().filename());
        assertEquals("image/png", event.message().contentType());
        assertEquals("/api/v1/attachment/99/download", event.message().downloadUrl());
    }

    private AttachmentService attachmentService() {
        return new AttachmentService(attachments, members, mock(Tika.class), storage,
                mock(ConversationRepo.class), users, messages, purge, mock(AccountPolicyService.class));
    }

    private MessageService messageService() {
        return new MessageService(messages, mock(ConversationRepo.class), members, users, purge,
                mock(ApplicationEventPublisher.class), mock(AccountPolicyService.class));
    }

    private Attachment attachment() {
        var sender = NebulaSecurityTest.member(10L, 1L, MemberRole.MEMBER).getUser();
        var message = new Message(NebulaSecurityTest.room(10L), sender, "file", MessageType.ATTACHMENT);
        var attachment = new Attachment(message, "dummy.txt", 1L, "text/plain", "attachments/dummy");
        attachment.setId(30L);
        message.addAttachment(attachment);
        return attachment;
    }
}
