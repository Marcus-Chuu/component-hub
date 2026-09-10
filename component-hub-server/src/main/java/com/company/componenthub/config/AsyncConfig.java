package com.company.componenthub.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

/**
 * description : AI 解析异步线程池配置，限制并发数和排队容量
 */
@Configuration
@EnableAsync
public class AsyncConfig {
    /**
     * description : 创建容量受限的 AI 任务执行器
     *
     * @param workers 工作线程数
     * @param queueCapacity 排队容量
     * @return 执行器
     */
    @Bean("aiTaskExecutor")
    Executor aiTaskExecutor(@Value("${component-hub.ai.worker-count:2}") int workers,
                            @Value("${component-hub.ai.queue-capacity:20}") int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(workers);
        executor.setMaxPoolSize(workers);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("ai-parse-");
        executor.initialize();
        return executor;
    }
}
