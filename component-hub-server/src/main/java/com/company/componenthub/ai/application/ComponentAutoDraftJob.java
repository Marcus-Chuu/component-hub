package com.company.componenthub.ai.application;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * description : 按配置周期触发仓库自动草稿扫描
 */
@Component
public class ComponentAutoDraftJob {
    /**
     * 自动草稿服务
     */
    private final AutoDraftService autoDraftService;

    /**
     * description : 创建定时任务
     *
     * @param autoDraftService 自动草稿服务
     */
    public ComponentAutoDraftJob(AutoDraftService autoDraftService) {
        this.autoDraftService = autoDraftService;
    }

    /**
     * description : 执行一次全部启用仓库的增量扫描
     */
    @Scheduled(cron = "${component-hub.ai.auto-draft.cron:0 0 3 * * *}")
    public void run() {
        autoDraftService.run();
    }
}
