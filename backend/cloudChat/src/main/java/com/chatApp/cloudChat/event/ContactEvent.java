package com.chatApp.cloudChat.event;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public record ContactEvent(Long recipientId, Map<String, Object> payload) {
    public ContactEvent {
        Objects.requireNonNull(recipientId);
        Map<String, Object> copy = new HashMap<>(payload);
        copy.put("targetId", recipientId);
        payload = Collections.unmodifiableMap(copy);
    }
}
