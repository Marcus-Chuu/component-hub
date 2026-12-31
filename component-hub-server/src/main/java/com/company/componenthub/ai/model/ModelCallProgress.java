package com.company.componenthub.ai.model;

import java.util.function.BiConsumer;

/** Optional task/SSE observer; no authentication or credentials are stored here. */
public final class ModelCallProgress {
    private static final ThreadLocal<BiConsumer<String, String>> OBSERVER = new ThreadLocal<>();
    private ModelCallProgress() { }
    public static Scope observe(BiConsumer<String, String> observer) {
        var previous = OBSERVER.get(); OBSERVER.set(observer);
        return () -> { if (previous == null) OBSERVER.remove(); else OBSERVER.set(previous); };
    }
    static BiConsumer<String, String> observer() {
        var observer = OBSERVER.get(); return observer == null ? (stage, message) -> { } : observer;
    }
    public interface Scope extends AutoCloseable { @Override void close(); }
}
