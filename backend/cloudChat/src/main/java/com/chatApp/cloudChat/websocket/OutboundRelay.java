package com.chatApp.cloudChat.websocket;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import com.chatApp.cloudChat.event.AvatarChanged;
import com.chatApp.cloudChat.event.ContactEvent;
import com.chatApp.cloudChat.event.MessageDeletedEvent;
import com.chatApp.cloudChat.event.ReactionEvent;
import com.chatApp.cloudChat.model.User;
import com.chatApp.cloudChat.repository.UsersRepo;

@Component
public class OutboundRelay {

    private final SimpMessagingTemplate messagingTemplate;
    private final UsersRepo usersRepo;

    public OutboundRelay(SimpMessagingTemplate messagingTemplate, UsersRepo usersRepo) {
        this.messagingTemplate = messagingTemplate;
        this.usersRepo = usersRepo;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onNebulaMessage(com.chatApp.cloudChat.event.NebulaMessageEvent event) {
        messagingTemplate.convertAndSend("/topic/conversation/"+event.conversationId(), event.message());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAvatarChanged(AvatarChanged event) {
        messagingTemplate.convertAndSend("/topic/avatars", event);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onContactEvent(ContactEvent event) {
        messagingTemplate.convertAndSendToUser(event.recipientId().toString(), "/queue/contacts", event.payload());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMessageChanged(com.chatApp.cloudChat.event.MessageChanged event) {
        messagingTemplate.convertAndSend("/topic/conversation/" + event.message().conversationId(),
                (Object) java.util.Map.of("kind", "messageChanged", "message", event.message()));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReaction(ReactionEvent event) {
        Object payload = java.util.Map.of(
                "kind", "reaction", "conversationId", event.conversationId(), "messageId", event.messageId(),
                "version", event.version(), "reactions", event.reactions());
        messagingTemplate.convertAndSend("/topic/conversation/" + event.conversationId(), payload);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMessageDeleted(MessageDeletedEvent event) {
        String deleterName = usersRepo.findById(event.deleterId())
                .map(User::getUsername)
                .orElse("Có người");
        Object payload = java.util.Map.of(
                "kind", "messageDeleted",
                "conversationId", event.conversationId(),
                "messageId", event.messageId(),
                "deleterId", event.deleterId(),
                "deleterName", deleterName);
        messagingTemplate.convertAndSend("/topic/conversation/" + event.conversationId(), payload);
    }
}
