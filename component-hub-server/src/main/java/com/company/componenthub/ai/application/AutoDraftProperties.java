package com.company.componenthub.ai.application;

import lombok.Getter;
import lombok.Setter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 自动扫描策略。纯访问器由 Lombok 生成，带默认值和范围约束的 setter 保留显式实现。 */
@Component
@ConfigurationProperties(prefix = "component-hub.ai.auto-draft")
@Getter
@Setter
public class AutoDraftProperties {
    /**
     * 是否启用自动草稿
     */
    private boolean enabled = false;

    /**
     * 调度表达式
     */
    private String cron = "0 0 3 * * *";

    /**
     * 覆盖策略
     */
    private OverwritePolicy overwrite = OverwritePolicy.SKIP;

    /**
     * 每仓库最大生成数
     */
    private int maxComponents = 20;

    /**
     * 模型编码
     */
    private String model = "";

    /**
     * 系统用户主键
     */
    private long systemUserId = 0;

    /**
     * 最大扫描结果数
     */
    private int maxScanResults = 200;

    /**
     * 设置覆盖策略
     *
     * @param overwrite 覆盖策略
     */
    public void setOverwrite(OverwritePolicy overwrite) {
        this.overwrite = overwrite == null ? OverwritePolicy.SKIP : overwrite;
    }

    /**
     * 设置每仓库最大生成数
     *
     * @param maxComponents 最大生成数
     */
    public void setMaxComponents(int maxComponents) {
        this.maxComponents = Math.max(1, maxComponents);
    }

    /**
     * 设置最大扫描结果数
     *
     * @param maxScanResults 最大结果数
     */
    public void setMaxScanResults(int maxScanResults) {
        this.maxScanResults = Math.min(Math.max(maxScanResults, 1), 500);
    }

    public enum OverwritePolicy {
        /**
         * 已存在同名组件则跳过，只新建不存在的草稿
         */
        SKIP,
        /**
         * 已存在同名组件则覆盖其草稿数据
         */
        OVERWRITE
    }
}
