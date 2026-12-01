package com.chatApp.cloudChat.service;

import com.chatApp.cloudChat.model.*;
import com.chatApp.cloudChat.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommunityLeadershipTransferTest {
    @Test
    void transferUpdatesRolesAndPreservesOtherCommunityMetadata() {
        var members = mock(ConversationMemberRepo.class);
        var resources = mock(NebulaRepo.class);
        var json = new ObjectMapper();
        var oldLeader = NebulaSecurityTest.member(10L, 1L, MemberRole.ADMIN);
        var newLeader = NebulaSecurityTest.member(10L, 2L, MemberRole.MEMBER);
        var meta = new NebulaResource();
        meta.id = "meta-10";
        meta.payload = json.writeValueAsString(Map.of("leaderId", 1L, "community", true, "children", List.of(20L)));
        when(members.findAllByConversationIdForUpdate(10L)).thenReturn(List.of(oldLeader, newLeader));
        when(resources.locked("meta-10")).thenReturn(Optional.of(meta));
        var service = new ConversationMemberService(members, mock(ConversationRepo.class), mock(UsersRepo.class),
                mock(ConversationPurgeService.class), mock(ApplicationEventPublisher.class), mock(FriendService.class),
                resources, json);

        service.transferAdmin(10L, 1L, 2L);

        assertEquals(MemberRole.MEMBER, oldLeader.getRole());
        assertEquals(MemberRole.ADMIN, newLeader.getRole());
        var data = json.readValue(meta.payload, Map.class);
        assertEquals(2L, ((Number) data.get("leaderId")).longValue());
        assertEquals(true, data.get("community"));
        assertEquals(1, ((List<?>) data.get("children")).size());
        verify(resources).save(meta);
    }
}
