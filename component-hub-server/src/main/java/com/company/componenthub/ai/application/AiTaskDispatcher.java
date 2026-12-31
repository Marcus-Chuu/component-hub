package com.company.componenthub.ai.application;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Semaphore;

/** Dispatch committed rows. A saturated local executor leaves them PENDING for the next scan. */
@Component
public class AiTaskDispatcher {
    private static final Logger log = LoggerFactory.getLogger(AiTaskDispatcher.class);
    private final AiTaskQueue queue;
    private final AiTaskService service;
    private final Executor executor;
    private final Semaphore slots;
    private final Map<String, Active> active = new ConcurrentHashMap<>();
    private volatile boolean stopping;
    private static final class Active {
        final AiTaskQueue.Input input;
        final Thread thread;
        boolean finished;
        Active(AiTaskQueue.Input input, Thread thread) { this.input = input; this.thread = thread; }
    }

    public AiTaskDispatcher(AiTaskQueue queue, AiTaskService service,
                            @Qualifier("aiTaskExecutor") Executor executor,
                            @Value("${component-hub.ai.worker-count:2}") int workers) {
        this.queue = queue;
        this.service = service;
        this.executor = executor;
        this.slots = new Semaphore(Math.max(1, workers));
    }

    @Scheduled(fixedDelayString = "${component-hub.ai.dispatch-interval:5000}")
    public void dispatch() {
        if (stopping) return;
        try {
            queue.recoverExpired();
            int available = slots.availablePermits();
            if (available == 0) return;
            for (long id : queue.pending(available)) {
                if (!slots.tryAcquire()) break;
                try { executor.execute(() -> execute(id)); }
                catch (RuntimeException exception) { slots.release(); log.warn("AI task dispatch deferred: task={}", id); }
            }
        } catch (RuntimeException exception) {
            log.error("AI task dispatch unavailable, pending rows retained", exception);
        }
    }

    private void execute(long id) {
        Active worker = null;
        try {
            if (stopping) return;
            var input = queue.claim(id);
            if (input == null) return;
            worker = new Active(input, Thread.currentThread());
            active.put(input.owner(), worker);
            service.executeClaimed(input);
        } catch (RuntimeException exception) {
            log.error("AI task worker stopped: task={}", id, exception);
        } finally {
            if (worker != null) synchronized (worker) {
                worker.finished = true;
                active.remove(worker.input.owner(), worker);
            }
            slots.release();
        }
    }

    @Scheduled(fixedDelay = 10000)
    public void heartbeat() {
        active.forEach((owner, worker) -> {
            synchronized (worker) {
                if (worker.finished) return;
                try {
                    if (!queue.renew(worker.input)) worker.thread.interrupt();
                } catch (RuntimeException exception) {
                    worker.thread.interrupt();
                    log.warn("AI task lease renewal failed: task={}", worker.input.id());
                }
            }
        });
    }

    @PreDestroy
    public void stop() {
        stopping = true;
        active.values().forEach(worker -> {
            synchronized (worker) { if (!worker.finished) worker.thread.interrupt(); }
        });
    }
}
