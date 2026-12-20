package com.chatApp.cloudChat.service;

import com.chatApp.cloudChat.model.*;
import com.chatApp.cloudChat.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

@org.springframework.test.context.ActiveProfiles("test")
@SpringBootTest
class SecurityPersistenceTest {
    // A persistent MySQL test schema can be reused across Maven runs.
    private static String testEmail(String prefix) {
        return prefix + "-" + java.util.UUID.randomUUID() + "@example.test";
    }

    @Autowired UsersRepo users;
    @Autowired ConversationRepo rooms;
    @Autowired ConversationMemberRepo members;
    @Autowired NebulaRepo resources;
    @Autowired NebulaService nebula;

    @Autowired ConversationMemberService membershipService;
    @Autowired MessagesRepo messages;
    @Autowired MessageService messageService;
    @Autowired ConversationService conversationService;
    @Autowired JdbcTemplate jdbc;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deletingRoomPurgesOwnedCardsAndUnlinksForwardedCards(boolean lastMemberLeaves) {
        var user = users.save(new User("purger", testEmail("purger"), "dummy"));
        var deleted = rooms.save(new Conversation(ConversationType.GROUP)).getConversationId();
        var kept = rooms.save(new Conversation(ConversationType.GROUP)).getConversationId();
        members.save(new ConversationMember(rooms.getReferenceById(deleted), user, MemberRole.ADMIN));
        members.save(new ConversationMember(rooms.getReferenceById(kept), user, MemberRole.ADMIN));
        String owned = nebulaCard(deleted, user.getId(), List.of(deleted, kept), true);
        String forwarded = nebulaCard(kept, user.getId(), List.of(kept, deleted), true);
        String unindexed = nebulaCard(kept, user.getId(), List.of(kept, deleted), false);

        if (lastMemberLeaves) {
            membershipService.leaveConversation(deleted, user.getId());
        } else {
            conversationService.deleteByConversationId(deleted, user.getId());
        }

        assertFalse(rooms.existsById(deleted));
        assertFalse(resources.existsById(owned));
        assertEquals(0, jdbc.queryForObject("select count(*) from nebula_visible_rooms where room_id = ? or resource_id = ?",
                Integer.class, deleted, owned));
        for (String id : List.of(forwarded, unindexed)) {
            var card = resources.findById(id).orElseThrow();
            assertEquals("{\"rooms\":[" + kept + "]}", card.payload);
            assertEquals(List.of(kept), jdbc.queryForList(
                    "select room_id from nebula_visible_rooms where resource_id = ?", Long.class, id));
        }
    }

    private String nebulaCard(Long origin, Long owner, List<Long> sharedRooms, boolean indexed) {
        var card = new NebulaResource();
        card.id = java.util.UUID.randomUUID().toString();
        card.type = "task";
        card.roomId = origin;
        card.ownerId = owner;
        card.payload = "{\"rooms\":" + sharedRooms + "}";
        if (indexed) {
            card.visibleRooms.addAll(sharedRooms);
            card.visibilityIndexed = true;
        }
        return resources.save(card).id;
    }

    @Test
    void demotedAdminCannotChangeRolesOrRemoveTheNewAdmin() {
        var former = users.save(new User("former", testEmail("former"), "dummy"));
        var current = users.save(new User("current", testEmail("current"), "dummy"));
        var room = rooms.save(new Conversation(ConversationType.GROUP));
        members.save(new ConversationMember(room, former, MemberRole.ADMIN));
        members.save(new ConversationMember(room, current, MemberRole.MEMBER));
        Long id = room.getConversationId();
        membershipService.transferAdmin(id, former.getId(), current.getId());
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> membershipService.changeRole(id, former.getId(), former.getId(), MemberRole.ADMIN));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> membershipService.removeMember(id, former.getId(), current.getId()));
        assertTrue(membershipService.isAdmin(id, current.getId()));
    }

    @Test
    void recalledTextCannotBeEditedOrReturnedByTheApi() {
        var sender = users.save(new User("sender", testEmail("recall"), "dummy"));
        var room = rooms.save(new Conversation(ConversationType.GROUP));
        members.save(new ConversationMember(room, sender, MemberRole.MEMBER));
        var message = messages.save(new Message(room, sender, "original", MessageType.TEXT));
        Long id = message.getMessageId();
        messageService.deleteByMessageId(id, sender.getId());
        assertThrows(IllegalStateException.class, () -> messageService.editMessage(id, sender.getId(),
                new com.chatApp.cloudChat.DTO.UpdateMessageRequest("replacement")));
        assertNull(messageService.findByMessageId(id, room.getConversationId(), sender.getId()).content());
    }

    @Test
    void staleProfileWriteCannotRestoreOldCredentials() {
        var stale = users.save(new User("alice", testEmail("version"), "old"));
        var current = users.findById(stale.getId()).orElseThrow();
        current.setPassword("new");
        current.bumpTokenVersion();
        users.saveAndFlush(current);
        stale.setUsername("changed");
        assertThrows(OptimisticLockingFailureException.class, () -> users.saveAndFlush(stale));
        var stored = users.findById(stale.getId()).orElseThrow();
        assertEquals("new", stored.getPassword());
        assertEquals(1, stored.getTokenVersion());
    }

    @Test
    void legacyForwardedResourceIsVisibleOnlyThroughCurrentMembership() {
        var viewer = users.save(new User("viewer", testEmail("viewer"), "dummy"));
        var room = rooms.save(new Conversation(ConversationType.GROUP));
        var membership = members.save(new ConversationMember(room, viewer, MemberRole.MEMBER));
        var card = new NebulaResource();
        card.id = "legacy-" + java.util.UUID.randomUUID();
        card.type = "task";
        card.roomId = 99999L;
        card.ownerId = viewer.getId();
        card.payload = "{\"rooms\":[" + room.getConversationId() + "]}";
        resources.save(card);
        assertTrue(nebula.indexLegacyBatch());
        assertEquals(List.of(card.id), nebula.list(viewer.getId(), "").stream().map(r -> r.get("id")).toList());
        assertTrue(nebula.list(viewer.getId(), card.id).isEmpty());
        members.delete(membership);
        assertTrue(nebula.list(viewer.getId(), "").isEmpty());
    }
}
