package com.company.componenthub.ai.application;

import com.company.componenthub.ai.dto.AiDtos;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * description : AI 任务 SSE 事件发布器，集中管理订阅、心跳、异常移除和连接完成生命周期
 */
@Component
public class AiTaskEventPublisher {
    private final com.company.componenthub.ai.infrastructure.mapper.AiTaskMapper tasks;
    public AiTaskEventPublisher(com.company.componenthub.ai.infrastructure.mapper.AiTaskMapper tasks) { this.tasks = tasks; }
    /**
     * 任务 SSE 连接表（任务主键 -> 连接列表）
     */
    private final Map<Long, CopyOnWriteArrayList<SseEmitter>> emitters = new ConcurrentHashMap<>();

    /**
     * description : 创建 SSE 订阅并立即发送任务当前状态
     *
     * @param taskId 任务主键
     * @param status 当前任务状态
     * @param timeout 任务超时
     * @return SSE 连接
     */
    public SseEmitter subscribe(Long taskId, AiDtos.TaskStatus status, Duration timeout) {
        SseEmitter emitter = new SseEmitter(timeout.plusSeconds(15).toMillis());
        emitters.computeIfAbsent(taskId, key -> new CopyOnWriteArrayList<>()).add(emitter);
        Runnable remove = () -> remove(taskId, emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(error -> remove.run());
        try {
            emitter.send(SseEmitter.event().name("task-status").data(
                    new AiDtos.ProgressEvent("task-status", status.stage(), status.progress(), status.status())));
            if (java.util.Set.of("COMPLETED", "FAILED", "CANCELLED", "TIMEOUT").contains(status.status())) {
                remove(taskId, emitter); safeComplete(emitter);
            } else startHeartbeat(taskId, emitter);
        } catch (IOException | IllegalStateException exception) {
            remove(taskId, emitter);
            safeComplete(emitter);
        }
        return emitter;
    }

    /**
     * description : 向任务的全部活动连接发布事件
     *
     * @param taskId 任务主键
     * @param type 事件类型
     * @param stage 执行阶段
     * @param progress 进度
     * @param message 提示信息
     */
    public void emit(Long taskId, String type, String stage, Integer progress, String message) {
        AiDtos.ProgressEvent event = new AiDtos.ProgressEvent(type, stage, progress, message);
        for (SseEmitter emitter : emitters.getOrDefault(taskId, new CopyOnWriteArrayList<>())) {
            try {
                emitter.send(SseEmitter.event().name(type).data(event));
            } catch (IOException | IllegalStateException exception) {
                remove(taskId, emitter);
                safeComplete(emitter);
            }
        }
    }

    /**
     * description : 完成并移除任务的全部 SSE 连接
     *
     * @param taskId 任务主键
     */
    public void complete(Long taskId) {
        List<SseEmitter> taskEmitters = emitters.remove(taskId);
        if (taskEmitters != null) taskEmitters.forEach(this::safeComplete);
    }

    /**
     * description : 启动虚拟线程心跳
     *
     * @param taskId 任务主键
     * @param emitter SSE 连接
     */
    private void startHeartbeat(Long taskId, SseEmitter emitter) {
        Thread.ofVirtual().name("ai-sse-heartbeat-" + taskId).start(() -> {
            try {
                while (active(taskId, emitter)) {
                    Thread.sleep(15_000);
                    if (active(taskId, emitter)) {
                        // Another Hub instance may own this task. Persisted state also closes remote streams.
                        var state = tasks.findTask(taskId);
                        if (state == null || java.util.Set.of("COMPLETED", "FAILED", "CANCELLED", "TIMEOUT").contains(state.status())) {
                            remove(taskId, emitter); safeComplete(emitter); return;
                        }
                        emitter.send(SseEmitter.event().name("task-progress").data(
                                new AiDtos.ProgressEvent("stage-progress", state.stage(), state.progress(), state.stage())));
                        emitter.send(SseEmitter.event().name("heartbeat").data(
                                new AiDtos.ProgressEvent("heartbeat", "heartbeat", null, "连接正常")));
                    }
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } catch (IOException | RuntimeException exception) {
                remove(taskId, emitter);
                safeComplete(emitter);
            }
        });
    }

    /**
     * description : 判断连接是否仍处于活动列表
     *
     * @param taskId 任务主键
     * @param emitter SSE 连接
     * @return 是否活动
     */
    private boolean active(Long taskId, SseEmitter emitter) {
        List<SseEmitter> taskEmitters = emitters.get(taskId);
        return taskEmitters != null && taskEmitters.contains(emitter);
    }

    /**
     * description : 从任务连接列表移除连接
     *
     * @param taskId 任务主键
     * @param emitter SSE 连接
     */
    private void remove(Long taskId, SseEmitter emitter) {
        List<SseEmitter> taskEmitters = emitters.get(taskId);
        if (taskEmitters == null) return;
        taskEmitters.remove(emitter);
        if (taskEmitters.isEmpty()) emitters.remove(taskId, taskEmitters);
    }

    /**
     * description : 幂等完成 SSE，忽略并发完成异常
     *
     * @param emitter SSE 连接
     */
    private void safeComplete(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (IllegalStateException ignored) {
            // HTTP 请求线程可能已经完成响应
        }
    }
}
