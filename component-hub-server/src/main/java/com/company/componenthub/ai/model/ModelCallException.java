package com.company.componenthub.ai.model;

import java.time.Duration;

/** Deliberately excludes remote bodies, keys and repository source from error messages. */
public final class ModelCallException extends RuntimeException {
    public enum Kind { QUEUE_FULL, QUEUE_TIMEOUT, EXECUTION_TIMEOUT, CANCELLED, CONTEXT_LIMIT,
        TOOL_LIMIT, AUTHENTICATION, QUOTA, RATE_LIMIT, TRANSIENT, BAD_REQUEST, RESPONSE_LIMIT, INVALID_RESPONSE, COORDINATION }
    private final Kind kind;
    private final Duration retryAfter;
    public ModelCallException(Kind kind, String message) { this(kind, message, Duration.ZERO); }
    public ModelCallException(Kind kind, String message, Duration retryAfter) {
        super(message); this.kind = kind; this.retryAfter = retryAfter;
    }
    public Kind kind() { return kind; }
    public Duration retryAfter() { return retryAfter; }
    public boolean retryable() { return kind == Kind.RATE_LIMIT || kind == Kind.TRANSIENT; }
}
