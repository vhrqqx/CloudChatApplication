package com.chatApp.cloudChat.exception;

public class RateLimitExceededException extends RuntimeException {
    private final long retryAfterSeconds;

    /**
     * Creates a rate-limit exception carrying the minimum wait time before retrying.
     * Clamps {@code retryAfterSeconds} to at least 1 second so the Retry-After header is always positive.
     */
    public RateLimitExceededException(String message, long retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    /**
     * Returns how many seconds the client should wait before retrying the request.
     */
    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
