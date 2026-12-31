package com.company.componenthub.ai.model;

import com.company.componenthub.ai.tools.RepoFileReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

@Component
public class ModelCallCoordinator {
    private static final Logger log = LoggerFactory.getLogger(ModelCallCoordinator.class);
    private final ModelExecutionProperties limits;
    private final Semaphore active;
    private final AtomicInteger admitted = new AtomicInteger();
    private final JdbcTemplate jdbc;

    @Autowired
    public ModelCallCoordinator(AiModelProperties properties, ObjectProvider<JdbcTemplate> jdbc) {
        this(properties.getExecution(), jdbc.getIfAvailable());
    }
    ModelCallCoordinator(ModelExecutionProperties limits, JdbcTemplate jdbc) {
        limits.validate(); this.limits = limits; this.jdbc = jdbc;
        active = new Semaphore(limits.getConcurrency(), true);
        if (limits.isSharedLimit() && jdbc == null) throw new IllegalArgumentException("Shared model limiting requires Oracle JDBC");
    }
    String execute(String phase, String model, ModelTokenBudget budget, Function<ModelInvocation, String> operation) {
        if (admitted.incrementAndGet() > limits.getConcurrency() + limits.getQueueCapacity()) {
            admitted.decrementAndGet();
            throw new ModelCallException(ModelCallException.Kind.QUEUE_FULL, "模型等待队列已满，请稍后重试");
        }
        String id = UUID.randomUUID().toString();
        var observer = ModelCallProgress.observer();
        long queued = System.nanoTime();
        long queueDeadline = queued + limits.getQueueTimeout().toNanos();
        boolean acquired = false;
        boolean handedOff = false;
        OracleModelLease shared = null;
        try {
            observer.accept("model-queued", "模型请求正在排队，尚未开始生成");
            log.info("模型排队：call={} phase={} model={} pending={} shared={}", id, phase, model, admitted.get(), limits.isSharedLimit());
            while (!(acquired = active.tryAcquire(Math.min(TimeUnit.SECONDS.toNanos(1), remainingQueue(queueDeadline)), TimeUnit.NANOSECONDS)))
                observer.accept("model-queued", "模型请求正在等待空闲配额");
            if (limits.isSharedLimit()) {
                while (shared == null) {
                    remainingQueue(queueDeadline);
                    try {
                        for (int slot = 1; slot <= limits.getConcurrency() && shared == null; slot++)
                            shared = OracleModelLease.tryAcquire(jdbc, limits.getSharedScope(), slot);
                    } catch (org.springframework.dao.DuplicateKeyException race) { /* Another instance won this slot. */ }
                    catch (RuntimeException failure) { throw new ModelCallException(ModelCallException.Kind.COORDINATION, "共享模型配额不可用，请检查 Oracle 租约表及数据库连接"); }
                    if (shared == null) { observer.accept("model-queued", "模型配额正由其他实例使用，继续排队"); Thread.sleep(500); }
                }
            }
            remainingQueue(queueDeadline);
            Duration duration = phase.equals("runtime") ? limits.getRuntimeTimeout() : limits.getGenerationTimeout();
            var invocation = new ModelInvocation(id, phase, model, System.nanoTime() + duration.toNanos(), budget, limits, observer);
            Path repository = RepoFileReader.boundRepository();
            var mdc = MDC.getCopyOfContextMap();
            var started = new AtomicBoolean();
            var released = new AtomicBoolean();
            OracleModelLease lease = shared;
            Runnable release = () -> { if (released.compareAndSet(false, true)) { if (lease != null) lease.close(); active.release(); admitted.decrementAndGet(); } };
            var future = new FutureTask<String>(() -> {
                started.set(true);
                if (mdc != null) MDC.setContextMap(mdc);
                ModelInvocation.CURRENT.set(invocation);
                if (repository != null) RepoFileReader.bind(repository);
                try {
                    invocation.check();
                    return operation.apply(invocation);
                } finally {
                    ModelInvocation.CURRENT.remove(); RepoFileReader.unbind(); MDC.clear(); release.run();
                }
            }) { @Override protected void done() { if (!started.get()) release.run(); } };
            Thread worker = Thread.ofVirtual().name("model-" + phase + "-" + id).unstarted(future);
            // Ownership has moved to the worker; an interrupted HTTP call retains its lease until it really exits.
            acquired = false; shared = null;
            handedOff = true;
            try { worker.start(); } catch (RuntimeException | Error failure) { release.run(); throw failure; }
            if (lease != null) lease.onLost(() -> {
                invocation.terminalFailure = new ModelCallException(ModelCallException.Kind.COORDINATION, "模型共享配额续约失败，已停止本次调用");
                invocation.cancel(); future.cancel(true); worker.interrupt();
            });
            log.info("模型开始：call={} phase={} model={} queueMs={} executionMs={}", id, phase, model, (System.nanoTime() - queued) / 1_000_000, duration.toMillis());
            try {
                while (true) {
                    observer.accept("model-running", "模型正在生成，请耐心等待");
                    try {
                        String result = future.get(Math.min(invocation.remainingNanos(), TimeUnit.SECONDS.toNanos(10)), TimeUnit.NANOSECONDS);
                        if (invocation.truncated) observer.accept("model-context-trimmed", "模型上下文已按预算裁剪，请核对生成结果中的依赖及说明");
                        log.info("模型完成：call={} phase={} model={} requests={} inputBound={} promptTokens={} completionTokens={} truncated={}",
                                id, phase, model, invocation.requests, invocation.inputBound, invocation.promptTokens, invocation.completionTokens, invocation.truncated);
                        return result;
                    } catch (TimeoutException heartbeat) { invocation.check(); }
                }
            } catch (ExecutionException failure) {
                if (failure.getCause() instanceof ModelCallException known) {
                    log.warn("模型结束：call={} phase={} model={} kind={} requests={} inputBound={}", id, phase, model, known.kind(), invocation.requests, invocation.inputBound);
                    throw known;
                }
                throw new ModelCallException(ModelCallException.Kind.BAD_REQUEST, "模型调用失败，请核对网关协议和模型参数");
            } catch (InterruptedException | CancellationException cancelled) {
                invocation.cancel(); future.cancel(true); worker.interrupt();
                if (cancelled instanceof InterruptedException) Thread.currentThread().interrupt();
                if (invocation.terminalFailure != null) throw invocation.terminalFailure;
                throw new ModelCallException(ModelCallException.Kind.CANCELLED, "模型调用已取消或共享配额失效");
            } catch (RuntimeException failure) {
                if (failure instanceof ModelCallException known)
                    log.warn("模型结束：call={} phase={} model={} kind={} requests={} inputBound={}", id, phase, model, known.kind(), invocation.requests, invocation.inputBound);
                invocation.cancel(); future.cancel(true); worker.interrupt(); throw failure;
            }
        } catch (ModelCallException failure) {
            if (!handedOff) log.warn("模型排队结束：call={} phase={} model={} kind={}", id, phase, model, failure.kind());
            throw failure;
        } catch (CancellationException cancelled) {
            throw new ModelCallException(ModelCallException.Kind.CANCELLED, "模型排队已取消");
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt(); throw new ModelCallException(ModelCallException.Kind.CANCELLED, "模型排队已取消");
        } finally {
            if (acquired) active.release();
            if (shared != null) shared.close();
            // Calls handed to a worker are decremented by that worker's release callback.
            if (!handedOff) admitted.decrementAndGet();
        }
    }
    private static long remainingQueue(long deadline) {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) throw new ModelCallException(ModelCallException.Kind.QUEUE_TIMEOUT, "模型排队超过等待时限，请稍后重试");
        return remaining;
    }
}
