package com.company.componenthub.ai.model;

import com.company.componenthub.ai.tools.RepoFileReader;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** 模型调用兼容层。托管网关自行管理时限，旧网关通过可取消任务保留相同截止时间和仓库上下文。 */
public final class ModelCalls {
    private ModelCalls() { }

    /**
     * description : 使用可取消 Future 执行限时模型调用
     *
     * @param gateway 模型网关
     * @param context 上下文
     * @param guidance 引导说明
     * @param modelName 模型名称
     * @param deadlineNanos 截止纳秒时间
     * @return 模型原始响应
     */
    public static String generate(ModelGateway gateway, String context, String guidance, String modelName,
                                       long deadlineNanos) throws Exception {
        return generate(gateway, null, context, guidance, modelName, deadlineNanos);
    }

    /**
     * description : 使用可取消 Future 执行限时模型调用，可指定系统提示词
     *
     * @param gateway 模型网关
     * @param systemPrompt 系统提示词，null 表示使用网关默认提示词
     * @param context 上下文
     * @param guidance 引导说明
     * @param modelName 模型名称
     * @param deadlineNanos 截止纳秒时间
     * @return 模型原始响应
     */
    public static String generate(ModelGateway gateway, String systemPrompt, String context, String guidance,
                                       String modelName, long deadlineNanos) throws Exception {
        if (gateway.managesCallLifecycle()) {
            return systemPrompt == null ? gateway.generate(context, guidance, modelName)
                    : gateway.generateWithSystem(systemPrompt, context, guidance, modelName);
        }
        Path repository = RepoFileReader.boundRepository();
        return beforeDeadline(() -> {
            if (repository != null) RepoFileReader.bind(repository);
            try {
                return systemPrompt == null ? gateway.generate(context, guidance, modelName)
                        : gateway.generateWithSystem(systemPrompt, context, guidance, modelName);
            } finally { RepoFileReader.unbind(); }
        }, deadlineNanos);
    }

    /** 执行可取消的旧网关调用，保留根异常并在超时或中断时结束工作线程。 */
    public static String beforeDeadline(java.util.concurrent.Callable<String> call, long deadlineNanos) throws Exception {
        long remainingNanos = deadlineNanos - System.nanoTime();
        if (remainingNanos <= 0) throw new TimeoutException("AI 解析总超时");
        FutureTask<String> future = new FutureTask<>(call);
        Thread worker = Thread.ofVirtual().name("ai-model-call").start(future);
        try {
            return future.get(remainingNanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException exception) {
            future.cancel(true);
            worker.interrupt();
            throw exception;
        } catch (ExecutionException exception) {
            // 解包 Future 包装，让网络/HTTP/限流等根因（如 “request was interrupted”）直接暴露到上层日志
            Throwable cause = exception.getCause();
            if (cause instanceof Exception root) throw root;
            throw exception;
        } catch (InterruptedException exception) {
            future.cancel(true);
            worker.interrupt();
            Thread.currentThread().interrupt();
            throw exception;
        }
    }
}
