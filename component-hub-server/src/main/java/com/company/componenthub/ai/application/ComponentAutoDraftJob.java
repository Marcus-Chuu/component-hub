package com.company.componenthub.ai.application;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * description : 按配置周期触发仓库自动草稿扫描，是否执行以数据库里的运行时开关为准
 */
@Component
public class ComponentAutoDraftJob {
    /**
     * 自动草稿服务
     */
    private final AutoDraftService autoDraftService;

    /**
     * 自动扫描控制面服务，提供运行时开关
     */
    private final AutoDraftControlService controlService;

    /**
     * description : 创建定时任务
     *
     * @param autoDraftService 自动草稿服务
     * @param controlService 自动扫描控制面服务
     */
    public ComponentAutoDraftJob(AutoDraftService autoDraftService, AutoDraftControlService controlService) {
        this.autoDraftService = autoDraftService;
        this.controlService = controlService;
    }

    /**
     * description : 执行一次全部启用仓库的增量扫描
     * 调度周期来自 component-hub.ai.auto-draft.cron，开关来自前端可切换的数据库配置
     */
    @Scheduled(cron = "${component-hub.ai.auto-draft.cron:0 0 3 * * *}")
    public void run() {
        if (!controlService.enabled()) return;
        autoDraftService.run();
    }
}
