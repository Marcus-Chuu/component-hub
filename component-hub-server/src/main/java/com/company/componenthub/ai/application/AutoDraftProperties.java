package com.company.componenthub.ai.application;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "component-hub.ai.auto-draft")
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
     * description : 返回是否启用自动草稿
     *
     * @return 是否启用
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * description : 设置是否启用自动草稿
     *
     * @param enabled 是否启用
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * description : 返回调度表达式
     *
     * @return Cron
     */
    public String getCron() {
        return cron;
    }

    /**
     * description : 设置调度表达式
     *
     * @param cron Cron
     */
    public void setCron(String cron) {
        this.cron = cron;
    }

    /**
     * description : 返回覆盖策略
     *
     * @return 覆盖策略
     */
    public OverwritePolicy getOverwrite() {
        return overwrite;
    }

    /**
     * description : 设置覆盖策略
     *
     * @param overwrite 覆盖策略
     */
    public void setOverwrite(OverwritePolicy overwrite) {
        this.overwrite = overwrite == null ? OverwritePolicy.SKIP : overwrite;
    }

    /**
     * description : 返回每仓库最大生成数
     *
     * @return 最大生成数
     */
    public int getMaxComponents() {
        return maxComponents;
    }

    /**
     * description : 设置每仓库最大生成数
     *
     * @param maxComponents 最大生成数
     */
    public void setMaxComponents(int maxComponents) {
        this.maxComponents = Math.max(1, maxComponents);
    }

    /**
     * description : 返回模型编码
     *
     * @return 模型编码
     */
    public String getModel() {
        return model;
    }

    /**
     * description : 设置模型编码
     *
     * @param model 模型编码
     */
    public void setModel(String model) {
        this.model = model;
    }

    /**
     * description : 返回系统用户主键
     *
     * @return 用户主键
     */
    public long getSystemUserId() {
        return systemUserId;
    }

    /**
     * description : 设置系统用户主键
     *
     * @param systemUserId 用户主键
     */
    public void setSystemUserId(long systemUserId) {
        this.systemUserId = systemUserId;
    }

    /**
     * description : 返回最大扫描结果数
     *
     * @return 最大结果数
     */
    public int getMaxScanResults() {
        return maxScanResults;
    }

    /**
     * description : 设置最大扫描结果数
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
