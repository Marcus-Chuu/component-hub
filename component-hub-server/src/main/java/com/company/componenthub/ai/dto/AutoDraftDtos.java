package com.company.componenthub.ai.dto;

/**
 * description : 自动草稿扫描管理端数据传输对象
 */
public final class AutoDraftDtos {
    private AutoDraftDtos() {
    }

    /**
     * description : 定时扫描开关与运行配置视图
     *
     * @param enabled 定时扫描是否启用，以数据库为准，开关即时生效
     * @param running 当前是否有扫描正在执行
     * @param cron 调度表达式，来自配置文件，改动需要重启
     * @param overwrite 同名组件的覆盖策略
     * @param maxComponents 每个仓库每轮最多处理的入口数
     * @param maxScanResults 每个仓库每轮最多收集的候选文件数
     * @param model 本次使用的模型编码
     * @param repositories 当前启用的仓库数量
     */
    public record SettingView(boolean enabled, boolean running, String cron, String overwrite,
                              int maxComponents, int maxScanResults, String model, int repositories) {
    }

    /**
     * description : 定时扫描开关更新请求
     *
     * @param enabled 目标状态
     */
    public record SettingRequest(Boolean enabled) {
    }

    /** 与定时开关分开提交，避免两个管理员互相覆盖设置。 */
    public record OverwriteRequest(String overwrite) {
    }

    /**
     * description : 手动触发扫描结果
     *
     * @param started 是否已经开始执行
     * @param message 结果说明
     */
    public record RunResponse(boolean started, String message) {
    }

    /**
     * description : 单条自动扫描日志
     *
     * @param id 主键
     * @param systemId 业务系统主键
     * @param systemName 业务系统名称
     * @param commitId 扫描时的 Git 提交号
     * @param status 执行状态
     * @param componentCount 生成组件数量
     * @param skippedCount 被判定为非组件文件而跳过的数量
     * @param errorMessage 失败原因
     * @param createdAt 执行时间
     */
    public record LogItem(Long id, Long systemId, String systemName, String commitId, String status,
                          int componentCount, int skippedCount, String errorMessage, String createdAt) {
    }
}
