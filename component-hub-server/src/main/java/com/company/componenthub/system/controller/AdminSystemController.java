package com.company.componenthub.system.controller;

import com.company.componenthub.common.dto.ApiResponse;
import com.company.componenthub.system.application.SystemQueryService;
import com.company.componenthub.system.dto.SystemDtos;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * description : 管理端业务系统查询接口，只返回登录人有权限维护的系统
 */
@RestController
@RequestMapping("/api/admin/systems")
public class AdminSystemController {
    /**
     * 系统查询服务
     */
    private final SystemQueryService service;

    /**
     * description : 创建控制器
     *
     * @param service 系统查询服务
     */
    public AdminSystemController(SystemQueryService service) {
        this.service = service;
    }

    /**
     * description : 查询当前用户可维护的业务系统
     *
     * @return 系统下拉选项
     */
    @GetMapping
    public ApiResponse<SystemDtos.SystemOptions> options() {
        return ApiResponse.success(service.options());
    }
}
