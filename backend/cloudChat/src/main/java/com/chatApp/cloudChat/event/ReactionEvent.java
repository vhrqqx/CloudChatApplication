package com.chatApp.cloudChat.event;

import java.util.Map;

public record ReactionEvent(Long conversationId, Long messageId, Map<Long, String> reactions, long version) {}
