package com.company.componenthub.ai.controller;

import com.company.componenthub.ai.application.PreviewBuildSettings;
import com.company.componenthub.common.dto.ApiResponse;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;

/** 管理员预览设置。服务层统一执行读取和修改权限校验。 */
@RestController
@RequestMapping("/api/admin/preview-settings")
public class AdminPreviewSettingsController {
    private final PreviewBuildSettings settings;

    public AdminPreviewSettingsController(PreviewBuildSettings settings) { this.settings = settings; }

    @GetMapping
    public ApiResponse<PreviewBuildSettings.View> view() { return ApiResponse.success(settings.view()); }

    @PutMapping
    public ApiResponse<PreviewBuildSettings.View> save(@RequestBody PreviewBuildSettings.Options options) throws IOException {
        return ApiResponse.success(settings.save(options));
    }

    @PostMapping("/retry")
    public ApiResponse<Boolean> retry() {
        settings.clearFailures();
        return ApiResponse.success(true);
    }
}
