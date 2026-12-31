package com.company.componenthub.ai.model;

import lombok.Getter;
import lombok.Setter;

import java.time.Duration;

/** 解析、演示和运行环境诊断共用的执行配额。访问器自动生成，启动校验统一由 validate 完成。 */
@Getter
@Setter
public class ModelExecutionProperties {
    private int concurrency = 1;
    private int queueCapacity = 32;
    private Duration queueTimeout = Duration.ofMinutes(20);
    private Duration generationTimeout = Duration.ofMinutes(10);
    private Duration runtimeTimeout = Duration.ofMinutes(3);
    private Duration connectTimeout = Duration.ofSeconds(10);
    private int maxAttempts = 3;
    private Duration retryDelay = Duration.ofSeconds(2);
    private int maxToolRounds = 8;
    private int maxResponseBytes = 4 * 1024 * 1024;
    private boolean sharedLimit = false;
    private String sharedScope = "component-hub-model";

    /** 检查并发、预算和时间范围，拒绝无效配置，避免静默放宽模型资源上限。 */
    public void validate() {
        if (concurrency < 1 || concurrency > 16 || queueCapacity < 0 || queueCapacity > 1000
                || maxAttempts < 1 || maxAttempts > 5 || maxToolRounds < 0 || maxToolRounds > 32
                || maxResponseBytes < 1024 || maxResponseBytes > 8 * 1024 * 1024)
            throw new IllegalArgumentException("Invalid component-hub.ai.execution limits");
        for (Duration d : new Duration[]{queueTimeout, generationTimeout, runtimeTimeout, connectTimeout, retryDelay})
            if (d == null || d.isNegative() || d.isZero() || d.compareTo(Duration.ofHours(2)) > 0)
                throw new IllegalArgumentException("Model durations must be positive and at most 2h");
        if (sharedScope == null || !sharedScope.matches("[A-Za-z0-9_.:-]{1,128}"))
            throw new IllegalArgumentException("Invalid model lease scope");
    }

}
