package com.chatApp.cloudChat.exception;

public class NebulaNotFoundException extends ResourceNotFoundException {
    public NebulaNotFoundException(String message) {
        super(message);
    }
}
