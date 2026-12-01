package com.chatApp.cloudChat.service;

import com.chatApp.cloudChat.controller.NebulaController;
import com.chatApp.cloudChat.exception.GlobalHandleException;
import com.chatApp.cloudChat.model.*;
import com.chatApp.cloudChat.repository.*;
import com.chatApp.cloudChat.security.AppUserPrincipal;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class NebulaSecurityTest {
    private final NebulaRepo resources = mock(NebulaRepo.class);
    private final ConversationRepo rooms = mock(ConversationRepo.class);
    private final ConversationMemberRepo members = mock(ConversationMemberRepo.class);
    private final UsersRepo users = mock(UsersRepo.class);
    private final MessagesRepo messages = mock(MessagesRepo.class);
    private final AccountPolicyService policies = mock(AccountPolicyService.class);
    private final ObjectMapper json = new ObjectMapper();
    private final NebulaService service = new NebulaService(resources, rooms, members, users, json,
            mock(ApplicationEventPublisher.class), mock(EntityManager.class), messages, policies);

    @BeforeEach
    void roomsExistWhenLocked() {
        when(rooms.lockById(anyLong())).thenAnswer(call -> Optional.of(room(call.getArgument(0))));
    }

    @Test
    void parentLeaderCannotMergeAChildWhereTheyAreOnlyAMember() {
        parentLeader(1L);
        when(rooms.findById(20L)).thenReturn(Optional.of(room(20L)));
        when(members.findAllByConversationIdForUpdate(20L))
                .thenReturn(List.of(member(20L, 1L, MemberRole.MEMBER)));

        assertThrows(AccessDeniedException.class, () -> service.create(1L, merge()));
        verify(resources, never()).save(any());
        verify(members, never()).save(any());
        verifyNoInteractions(messages);
    }

    @Test
    void ordinaryChildMemberCannotSubmitAMergeRequest() {
        when(members.existsByConversation_IdAndUser_Id(10L, 2L)).thenReturn(true);
        when(rooms.findById(10L)).thenReturn(Optional.of(room(10L)));
        when(rooms.findById(20L)).thenReturn(Optional.of(room(20L)));
        when(members.findAllByConversationIdForUpdate(20L))
                .thenReturn(List.of(member(20L, 2L, MemberRole.MEMBER)));

        assertThrows(AccessDeniedException.class, () -> service.create(2L, merge()));
        verify(resources, never()).save(any());
        verifyNoInteractions(messages);
    }

    @Test
    void approvalRejectsAProposerWhoHasLostChildAdminAuthority() {
        parentLeader(1L);
        NebulaResource request = resource("request", "merge", 10L, 2L,
                Map.of("childId", 20L, "status", "open", "color", "#3B82F6"));
        when(resources.locked("request")).thenReturn(Optional.of(request));
        when(members.existsByConversation_IdAndUser_Id(10L, 2L)).thenReturn(true);
        when(rooms.findById(20L)).thenReturn(Optional.of(room(20L)));
        when(members.findAllByConversationIdForUpdate(20L))
                .thenReturn(List.of(member(20L, 2L, MemberRole.MEMBER)));

        assertThrows(AccessDeniedException.class,
                () -> service.update(1L, "request", Map.of("action", "approve")));
        assertTrue(request.payload.contains("open"));
        verify(resources, never()).save(any());
        verify(members, never()).save(any());
    }

    @Test
    void parentLeaderAndCurrentChildAdminCanApproveAMerge() {
        parentLeader(1L);
        NebulaResource request = resource("request", "merge", 10L, 2L,
                Map.of("childId", 20L, "status", "open", "color", "#3B82F6"));
        when(resources.locked("request")).thenReturn(Optional.of(request));
        when(members.existsByConversation_IdAndUser_Id(10L, 2L)).thenReturn(true);
        when(rooms.findById(10L)).thenReturn(Optional.of(room(10L)));
        when(rooms.findById(20L)).thenReturn(Optional.of(room(20L)));
        var childAdmin = member(20L, 2L, MemberRole.ADMIN);
        when(members.findAllByConversationIdForUpdate(20L)).thenReturn(List.of(childAdmin));
        when(members.findByConversation_Id(20L)).thenReturn(List.of(childAdmin));
        when(users.findById(2L)).thenReturn(Optional.of(childAdmin.getUser()));

        var result = service.update(1L, "request", Map.of("action", "approve"));
        assertEquals("active", result.get("status"));
        verify(resources).save(argThat(r -> r.id.equals("meta-20") && r.payload.contains("parentId")));
        verify(members).save(argThat(m -> m.getUserId().equals(2L)));
    }

    @Test
    void blockedDirectContactCannotCreateCardsOrMetadata() {
        when(members.existsByConversation_IdAndUser_Id(10L, 1L)).thenReturn(true);
        doThrow(new AccessDeniedException("blocked")).when(policies).requireConversationAllowed(10L, 1L);

        for (String type : List.of("task", "meta")) {
            assertThrows(AccessDeniedException.class,
                    () -> service.create(1L, Map.of("roomId", 10L, "type", type)));
        }
        verify(resources, never()).save(any());
        verifyNoInteractions(messages);
    }

    @Test
    void forwardingToBlockedContactDoesNotExpandResourceAccess() {
        NebulaResource task = resource("task", "task", 10L, 1L, Map.of("rooms", List.of(10L)));
        String before = task.payload;
        when(resources.locked("task")).thenReturn(Optional.of(task));
        when(members.existsByConversation_IdAndUser_Id(10L, 1L)).thenReturn(true);
        when(members.existsByConversation_IdAndUser_Id(20L, 1L)).thenReturn(true);
        doThrow(new AccessDeniedException("blocked")).when(policies).requireConversationAllowed(20L, 1L);

        assertThrows(AccessDeniedException.class,
                () -> service.update(1L, "task", Map.of("action", "forward", "targetId", 20L)));
        assertEquals(before, task.payload);
        verify(resources, never()).save(any());
        verifyNoInteractions(messages);
    }

    @Test
    void forwardedOnlyMemberCannotVoteOrAddPollOptions() {
        var poll = forwardedPoll();
        String original = poll.payload;
        when(members.existsByConversation_IdAndUser_Id(20L, 2L)).thenReturn(true);

        assertThrows(AccessDeniedException.class,
                () -> service.update(2L, poll.id, Map.of("action", "vote", "choices", List.of(1L))));
        assertThrows(AccessDeniedException.class,
                () -> service.update(2L, poll.id, Map.of("action", "addOption", "text", "Third")));
        assertEquals(original, poll.payload);
        verify(resources, never()).save(any());
    }

    @Test
    void originalRoomMemberCanVoteAndAddPollOptions() {
        var poll = forwardedPoll();
        when(members.existsByConversation_IdAndUser_Id(10L, 2L)).thenReturn(true);

        var voted = service.update(2L, poll.id, Map.of("action", "vote", "choices", List.of(1L)));
        assertEquals(List.of(1), ((Map<?, ?>) voted.get("votes")).get("2"));

        var edited = service.update(2L, poll.id, Map.of("action", "addOption", "text", "Third"));
        assertEquals(Map.of("id", 3, "text", "Third"), ((List<?>) edited.get("options")).getLast());
    }

    private NebulaResource forwardedPoll() {
        var poll = resource("poll", "poll", 10L, 1L, Map.of(
                "rooms", List.of(10L, 20L), "allowOptions", true,
                "options", List.of(Map.of("id", 1, "text", "First"), Map.of("id", 2, "text", "Second"))));
        when(resources.locked(poll.id)).thenReturn(Optional.of(poll));
        return poll;
    }

    @Test
    void missingCardReturns404() throws Exception {
        requestStatus(patch("/api/v1/nebula/missing").content("{\"action\":\"complete\"}"), 404);
    }

    @Test
    void missingTaskStepReturns404() throws Exception {
        var task = resource("task", "task", 10L, 1L, Map.of("steps", List.of()));
        when(resources.locked(task.id)).thenReturn(Optional.of(task));
        when(members.existsByConversation_IdAndUser_Id(10L, 1L)).thenReturn(true);

        requestStatus(patch("/api/v1/nebula/task").content("{\"action\":\"toggleStep\",\"stepId\":\"missing\"}"), 404);
        verify(resources, never()).save(any());
    }

    @Test
    void recruitWithoutMaxMembersReturns400BeforeSaving() throws Exception {
        when(members.existsByConversation_IdAndUser_Id(10L, 1L)).thenReturn(true);
        when(rooms.findById(10L)).thenReturn(Optional.of(room(10L)));

        requestStatus(post("/api/v1/nebula").content("""
                {"roomId":10,"type":"recruit","title":"Recruit","color":"#3B82F6"}
                """), 400);
        verify(resources, never()).save(any());
        verifyNoInteractions(messages);
    }

    private void requestStatus(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
            int expected) throws Exception {
        var principal = new AppUserPrincipal(member(10L, 1L, MemberRole.MEMBER).getUser());
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null, principal.getAuthorities()));
        SecurityContextHolder.setContext(context);
        try {
            MockMvcBuilders.standaloneSetup(new NebulaController(service))
                    .setControllerAdvice(new GlobalHandleException())
                    .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                    .build()
                    .perform(request.contentType(MediaType.APPLICATION_JSON))
                    .andExpect(status().is(expected));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void staleMetadataDoesNotGrantDemotedLeaderCommunityActions() {
        when(resources.findById("meta-10")).thenReturn(Optional.of(
                resource("meta-10", "meta", 10L, 1L, Map.of("leaderId", 1L))));
        when(members.existsByConversation_IdAndUser_Id(10L, 1L)).thenReturn(true);
        when(rooms.findById(10L)).thenReturn(Optional.of(room(10L)));

        assertThrows(AccessDeniedException.class,
                () -> service.create(1L, Map.of("roomId", 10L, "type", "subgroup")));
        verify(rooms, never()).save(any());
    }

    @Test
    void metadataViewFallsBackToCurrentAdminAfterLeaderDemotion() {
        var meta = resource("meta-10", "meta", 10L, 1L, Map.of("leaderId", 1L));
        when(resources.findById(meta.id)).thenReturn(Optional.of(meta));
        when(resources.visibleAfter(eq(2L), eq(""), any())).thenReturn(List.of(meta));
        when(members.existsByConversation_IdAndUser_Id(10L, 2L)).thenReturn(true);
        when(members.findByConversation_Id(10L)).thenReturn(List.of(
                member(10L, 1L, MemberRole.MEMBER), member(10L, 2L, MemberRole.ADMIN)));

        assertEquals(2L, service.list(2L, "").getFirst().get("leaderId"));
    }

    private void parentLeader(long id) {
        when(members.existsByConversation_IdAndUser_Id(10L, id)).thenReturn(true);
        when(members.existsByConversation_IdAndUser_IdAndRole(10L, id, MemberRole.ADMIN)).thenReturn(true);
        when(members.findByConversation_Id(10L)).thenReturn(List.of(member(10L, id, MemberRole.ADMIN)));
    }

    private Map<String, Object> merge() {
        return Map.of("roomId", 10L, "childId", 20L, "type", "merge", "title", "Merge", "color", "#3B82F6");
    }

    private NebulaResource resource(String id, String type, long room, long owner, Map<String, Object> data) {
        var r = new NebulaResource();
        r.id = id;
        r.type = type;
        r.roomId = room;
        r.ownerId = owner;
        r.payload = json.writeValueAsString(data);
        return r;
    }

    static Conversation room(long id) {
        var room = new Conversation(ConversationType.GROUP);
        room.setConversationId(id);
        return room;
    }

    static ConversationMember member(long roomId, long userId, MemberRole role) {
        var user = new User("user" + userId, "user" + userId + "@example.test", "dummy");
        user.setId(userId);
        return new ConversationMember(room(roomId), user, role);
    }
}
