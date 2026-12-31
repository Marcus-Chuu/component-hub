package com.company.componenthub.ai.controller;

import com.company.componenthub.ai.application.AutoDraftControlService;
import com.company.componenthub.ai.dto.AutoDraftDtos;
import com.company.componenthub.common.dto.ApiResponse;
import com.company.componenthub.common.dto.PageResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * description : 管理端自动扫描接口：定时扫描开关、手动触发与执行日志
 */
@RestController
@RequestMapping("/api/admin/ai/auto-draft")
public class AdminAutoDraftController {
    /**
     * 自动扫描控制面服务
     */
    private final AutoDraftControlService controlService;

    /**
     * description : 创建控制器
     *
     * @param controlService 自动扫描控制面服务
     */
    public AdminAutoDraftController(AutoDraftControlService controlService) {
        this.controlService = controlService;
    }

    /**
     * description : 查询定时扫描开关与运行配置
     *
     * @return 开关视图
     */
    @GetMapping
    public ApiResponse<AutoDraftDtos.SettingView> setting() {
        return ApiResponse.success(controlService.view());
    }

    /**
     * description : 更新定时扫描开关，仅管理员可操作
     *
     * @param request 开关请求
     * @return 更新后的开关视图
     */
    @PutMapping
    public ApiResponse<AutoDraftDtos.SettingView> updateSetting(@RequestBody AutoDraftDtos.SettingRequest request) {
        return ApiResponse.success(controlService.updateEnabled(request == null ? null : request.enabled()));
    }

    /** 单独设置从下一轮开始使用的覆盖策略。 */
    @PutMapping("/overwrite")
    public ApiResponse<AutoDraftDtos.SettingView> updateOverwrite(@RequestBody AutoDraftDtos.OverwriteRequest request) {
        return ApiResponse.success(controlService.updateOverwrite(request.overwrite()));
    }

    /**
     * description : 手动触发一次扫描，忽略定时开关
     *
     * @return 触发结果
     */
    @PostMapping("/run")
    public ApiResponse<AutoDraftDtos.RunResponse> run() {
        return ApiResponse.success(controlService.trigger());
    }

    /**
     * description : 分页查询扫描执行日志
     *
     * @param pageNo 页码
     * @param pageSize 每页条数
     * @return 分页日志
     */
    @GetMapping("/logs")
    public ApiResponse<PageResponse<AutoDraftDtos.LogItem>> logs(@RequestParam(required = false) Integer pageNo,
                                                                @RequestParam(required = false) Integer pageSize) {
        return ApiResponse.success(controlService.logs(pageNo, pageSize));
    }
}
