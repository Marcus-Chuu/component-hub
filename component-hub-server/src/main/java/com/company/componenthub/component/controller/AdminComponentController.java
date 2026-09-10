package com.company.componenthub.component.controller;

import com.company.componenthub.common.dto.ApiResponse;
import com.company.componenthub.component.dto.AdminComponentDtos;
import com.company.componenthub.component.application.AdminComponentService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * description : 后台组件维护 HTTP 接口
 */
@RestController
@RequestMapping("/api/admin/components")
public class AdminComponentController {
    /**
     * 组件管理服务
     */
    private final AdminComponentService service;

    /**
     * description : 创建控制器
     *
     * @param service 组件维护服务
     */
    public AdminComponentController(AdminComponentService service) {
        this.service = service;
    }

    /**
     * description : 查询后台组件列表
     *
     * @param keyword 关键字
     * @param status 状态
     * @return 组件列表
     */
    @GetMapping
    public ApiResponse<List<AdminComponentDtos.ListItem>> list(@RequestParam(required = false) String keyword,
                                                               @RequestParam(required = false) String status) {
        return ApiResponse.success(service.list(keyword, status));
    }

    /**
     * description : 查询组件编辑详情
     *
     * @param id 组件主键
     * @return 编辑详情
     */
    @GetMapping("/{id}")
    public ApiResponse<AdminComponentDtos.EditDetail> detail(@PathVariable Long id) {
        return ApiResponse.success(service.detail(id));
    }

    /**
     * description : 查询组件预览详情
     *
     * @param id 组件主键
     * @return 预览详情
     */
    @GetMapping("/{id}/preview")
    public ApiResponse<AdminComponentDtos.EditDetail> preview(@PathVariable Long id) {
        return ApiResponse.success(service.detail(id));
    }

    /**
     * description : 创建组件草稿
     *
     * @param request 保存请求
     * @return 保存结果
     */
    @PostMapping
    public ApiResponse<AdminComponentDtos.SaveResponse> create(@Valid @RequestBody AdminComponentDtos.SaveRequest request) {
        return ApiResponse.success(service.create(request));
    }

    /**
     * description : 更新组件草稿
     *
     * @param id 组件主键
     * @param request 保存请求
     * @return 保存结果
     */
    @PutMapping("/{id}")
    public ApiResponse<AdminComponentDtos.SaveResponse> update(@PathVariable Long id,
                                                               @Valid @RequestBody AdminComponentDtos.SaveRequest request) {
        return ApiResponse.success(service.update(id, request));
    }

    /**
     * description : 发布组件
     *
     * @param id 组件主键
     * @param request 发布请求
     * @return 发布结果
     */
    @PostMapping("/{id}/publish")
    public ApiResponse<AdminComponentDtos.SaveResponse> publish(@PathVariable Long id,
                                                                @Valid @RequestBody AdminComponentDtos.PublishRequest request) {
        return ApiResponse.success(service.publish(id, request));
    }

    /**
     * description : 逻辑删除组件
     *
     * @param id 组件主键
     * @return 成功响应
     */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.success();
    }
}
