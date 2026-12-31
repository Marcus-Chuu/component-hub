package com.company.componenthub.ai.application;

import com.company.componenthub.ai.dto.AutoDraftDtos;
import com.company.componenthub.ai.infrastructure.mapper.AutoDraftMapper;
import com.company.componenthub.ai.infrastructure.mapper.AutoDraftSettingMapper;
import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.common.dto.PageResponse;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.repository.application.RepositoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * description : 自动扫描控制面服务：定时扫描开关（数据库持久化，即时生效）、运行状态与执行日志
 * 调度周期仍来自配置文件 component-hub.ai.auto-draft.cron，开关改为运行时可切换
 */
@Service
public class AutoDraftControlService {
    private static final Logger log = LoggerFactory.getLogger(AutoDraftControlService.class);

    /**
     * 自动扫描开关数据访问
     */
    private final AutoDraftSettingMapper settingMapper;

    /**
     * 自动草稿数据访问，用于读取执行日志
     */
    private final AutoDraftMapper autoDraftMapper;

    /**
     * 自动草稿配置
     */
    private final AutoDraftProperties properties;

    /**
     * 仓库服务，用于统计启用仓库数
     */
    private final RepositoryService repositoryService;

    /**
     * 扫描执行器
     */
    private final AutoDraftService autoDraftService;

    /**
     * 当前用户
     */
    private final CurrentUser currentUser;

    /**
     * 审计服务
     */
    private final AuditService auditService;

    /**
     * description : 创建自动扫描控制面服务
     *
     * @param settingMapper 开关数据访问
     * @param autoDraftMapper 自动草稿数据访问
     * @param properties 自动草稿配置
     * @param repositoryService 仓库服务
     * @param autoDraftService 扫描执行器
     * @param currentUser 当前用户
     * @param auditService 审计服务
     */
    public AutoDraftControlService(AutoDraftSettingMapper settingMapper, AutoDraftMapper autoDraftMapper,
                                   AutoDraftProperties properties, RepositoryService repositoryService,
                                   AutoDraftService autoDraftService, CurrentUser currentUser,
                                   AuditService auditService) {
        this.settingMapper = settingMapper;
        this.autoDraftMapper = autoDraftMapper;
        this.properties = properties;
        this.repositoryService = repositoryService;
        this.autoDraftService = autoDraftService;
        this.currentUser = currentUser;
        this.auditService = auditService;
    }

    /**
     * description : 查询定时扫描是否启用
     * 以数据库为准，配置项 component-hub.ai.auto-draft.enabled 只作为配置行缺失时的初始值
     *
     * @return 是否启用
     */
    public synchronized boolean enabled() {
        Boolean stored = settingMapper.findEnabled();
        if (stored != null) return stored;
        try {
            settingMapper.seed(properties.isEnabled(), properties.getSystemUserId());
        } catch (Exception exception) {
            // 并发初始化时另一线程可能已经插入，读取结果即可
            log.warn("初始化自动扫描开关配置行失败：{}", exception.getMessage());
        }
        Boolean seeded = settingMapper.findEnabled();
        return seeded != null ? seeded : properties.isEnabled();
    }

    /**
     * description : 查询开关与运行配置视图
     *
     * @return 视图
     */
    public AutoDraftDtos.SettingView view() {
        return new AutoDraftDtos.SettingView(enabled(), autoDraftService.isRunning(), properties.getCron(),
                autoDraftService.overwritePolicy().name(), properties.getMaxComponents(), properties.getMaxScanResults(),
                autoDraftService.modelName(), repositoryService.enabledRepositories().size());
    }

    /**
     * description : 更新定时扫描开关，仅管理员可操作，写库后即时生效
     *
     * @param enabled 目标状态
     * @return 更新后的视图
     */
    public AutoDraftDtos.SettingView updateEnabled(Boolean enabled) {
        CurrentUser.UserIdentity user = currentUser.required();
        if (!user.admin()) throw new BusinessException("AUTH_403", "只有管理员可以修改自动扫描开关");
        if (enabled == null) throw new BusinessException("AUTO_DRAFT_SETTING", "请指定开关状态");
        if (settingMapper.updateEnabled(enabled, user.id()) == 0) {
            settingMapper.seed(enabled, user.id());
        }
        auditService.success(user.id(), "AUTO_DRAFT_SETTING_UPDATE", "AUTO_DRAFT_SETTING", 1L,
                enabled ? "启用定时扫描" : "停用定时扫描");
        log.info("自动扫描开关已更新：enabled={}，操作人={}", enabled, user.id());
        return view();
    }

    /** 更改策略只影响后续扫描，保留本轮开始时的选择。 */
    public AutoDraftDtos.SettingView updateOverwrite(String policy) {
        CurrentUser.UserIdentity user = currentUser.required();
        if (!user.admin()) throw new BusinessException("AUTH_403", "只有管理员可以修改自动扫描覆盖策略");
        if (!"SKIP".equals(policy) && !"OVERWRITE".equals(policy)) {
            throw new BusinessException("AUTO_DRAFT_SETTING", "覆盖策略仅支持 SKIP 或 OVERWRITE");
        }
        enabled(); // 首次使用时按部署配置初始化单行设置
        if (settingMapper.updateOverwrite(policy, user.id()) != 1) {
            throw new BusinessException("AUTO_DRAFT_SETTING", "扫描设置保存失败，请刷新后重试");
        }
        auditService.success(user.id(), "AUTO_DRAFT_SETTING_UPDATE", "AUTO_DRAFT_SETTING", 1L,
                "自动扫描覆盖策略 " + policy);
        return view();
    }

    /**
     * description : 手动触发一次扫描，忽略定时开关，已有任务在执行时直接返回
     *
     * @return 触发结果
     */
    public AutoDraftDtos.RunResponse trigger() {
        CurrentUser.UserIdentity user = currentUser.required();
        if (!user.admin()) throw new BusinessException("AUTH_403", "只有管理员可以手动触发扫描");
        if (!autoDraftService.trigger()) {
            return new AutoDraftDtos.RunResponse(false, "已有扫描任务在执行中，请稍后查看执行日志");
        }
        auditService.success(user.id(), "AUTO_DRAFT_TRIGGER", "AUTO_DRAFT_LOG", null, "手动触发扫描");
        return new AutoDraftDtos.RunResponse(true, "已开始扫描，可在下方执行日志查看结果");
    }

    /**
     * description : 分页查询扫描日志；管理员看全部，维护者只看本部门系统的记录
     *
     * @param pageNo 页码，从 1 开始
     * @param pageSize 每页条数
     * @return 分页日志
     */
    public PageResponse<AutoDraftDtos.LogItem> logs(Integer pageNo, Integer pageSize) {
        CurrentUser.UserIdentity user = currentUser.required();
        Long departmentId = user.admin() ? null : user.departmentId();
        int page = pageNo == null || pageNo < 1 ? 1 : pageNo;
        int size = pageSize == null || pageSize < 1 ? 10 : Math.min(pageSize, 100);
        long total = autoDraftMapper.countLogs(departmentId);
        List<AutoDraftDtos.LogItem> records = total == 0
                ? List.of()
                : autoDraftMapper.findLogs(departmentId, (page - 1) * size, size);
        return new PageResponse<>(records, page, size, total);
    }
}
