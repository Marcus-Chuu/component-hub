package com.company.componenthub.repository.controller;

import com.company.componenthub.common.dto.ApiResponse;
import com.company.componenthub.repository.dto.RepositoryDtos;
import com.company.componenthub.repository.application.RepositoryService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * description : 系统 Git 仓库配置 HTTP 接口
 */
@RestController
@RequestMapping("/api/admin/system-repositories")
public class RepositoryController {
    /**
     * 仓库服务
     */
    private final RepositoryService service;

    /**
     * description : 创建控制器
     *
     * @param service 仓库服务
     */
    public RepositoryController(RepositoryService service) {
        this.service = service;
    }

    /**
     * description : 查询仓库配置列表
     *
     * @return 仓库配置
     */
    @GetMapping
    public ApiResponse<List<RepositoryDtos.RepositoryItem>> list() {
        return ApiResponse.success(service.list());
    }

    /**
     * description : 按系统查询仓库
     *
     * @param systemId 系统主键
     * @return 仓库配置
     */
    @GetMapping("/system/{systemId}")
    public ApiResponse<RepositoryDtos.RepositoryItem> bySystem(@PathVariable Long systemId) {
        return ApiResponse.success(service.findBySystem(systemId));
    }

    /**
     * description : 新增仓库配置
     *
     * @param request 保存参数
     * @return 仓库配置
     */
    @PostMapping
    public ApiResponse<RepositoryDtos.RepositoryItem> create(@Valid @RequestBody RepositoryDtos.SaveRequest request) {
        return ApiResponse.success(service.create(request));
    }

    /**
     * description : 更新仓库配置
     *
     * @param id 仓库主键
     * @param request 保存参数
     * @return 仓库配置
     */
    @PutMapping("/{id}")
    public ApiResponse<RepositoryDtos.RepositoryItem> update(@PathVariable Long id,
                                                             @Valid @RequestBody RepositoryDtos.SaveRequest request) {
        return ApiResponse.success(service.update(id, request));
    }

    /**
     * description : 检测仓库连接
     *
     * @param id 仓库主键
     * @return 检测结果
     */
    @PostMapping("/{id}/check")
    public ApiResponse<RepositoryDtos.CheckResult> check(@PathVariable Long id) {
        return ApiResponse.success(service.check(id));
    }
}
