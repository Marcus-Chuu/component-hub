package com.company.componenthub.ai.model;

import org.springframework.http.client.ClientHttpResponse;

import java.util.concurrent.atomic.AtomicReference;

final class ModelInvocation {
    static final ThreadLocal<ModelInvocation> CURRENT = new ThreadLocal<>();
    final String id;
    final String phase;
    final String model;
    final long deadline;
    final ModelTokenBudget budget;
    final ModelExecutionProperties limits;
    final java.util.function.BiConsumer<String, String> progress;
    final AtomicReference<ClientHttpResponse> response = new AtomicReference<>();
    volatile boolean cancelled;
    volatile ModelCallException terminalFailure;
    int requests;
    int attemptRequests;
    int inputBound;
    long promptTokens = -1;
    long completionTokens = -1;
    int usageRequest = -1;
    long requestPromptTokens;
    long requestCompletionTokens;
    boolean truncated;
    ModelInvocation(String id, String phase, String model, long deadline, ModelTokenBudget budget,
                    ModelExecutionProperties limits, java.util.function.BiConsumer<String, String> progress) {
        this.id = id; this.phase = phase; this.model = model; this.deadline = deadline;
        this.budget = budget; this.limits = limits; this.progress = progress;
    }
    long remainingNanos() { check(); return Math.max(1, deadline - System.nanoTime()); }
    void check() {
        if (terminalFailure != null) throw terminalFailure;
        if (cancelled || Thread.currentThread().isInterrupted())
            throw new ModelCallException(ModelCallException.Kind.CANCELLED, "模型调用已取消");
        if (System.nanoTime() >= deadline)
            throw new ModelCallException(ModelCallException.Kind.EXECUTION_TIMEOUT, "模型生成达到执行时限");
    }
    void cancel() {
        cancelled = true;
        var active = response.getAndSet(null);
        if (active != null) {
            try { active.close(); } catch (RuntimeException ignored) { /* Cancellation must still interrupt the worker. */ }
        }
    }
    static ModelInvocation current() {
        var current = CURRENT.get();
        if (current == null) throw new IllegalStateException("Missing model invocation context");
        current.check(); return current;
    }
}
