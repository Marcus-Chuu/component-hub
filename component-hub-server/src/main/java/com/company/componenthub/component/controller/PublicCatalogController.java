package com.company.componenthub.component.controller;

import com.company.componenthub.common.dto.ApiResponse;
import com.company.componenthub.common.dto.PageResponse;
import com.company.componenthub.component.dto.CatalogDtos;
import com.company.componenthub.component.application.PublicCatalogService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * description : 公开组件目录 HTTP 接口
 */
@RestController
@RequestMapping("/api/public")
public class PublicCatalogController {
    /**
     * 公开目录服务
     */
    private final PublicCatalogService service;

    /**
     * description : 创建控制器
     *
     * @param service 公开目录服务
     */
    public PublicCatalogController(PublicCatalogService service) {
        this.service = service;
    }

    /**
     * description : 查询部门
     *
     * @return 部门列表
     */
    @GetMapping("/departments")
    public ApiResponse<List<CatalogDtos.DepartmentItem>> departments() {
        return ApiResponse.success(service.departments());
    }

    /**
     * description : 查询系统
     *
     * @return 系统列表
     */
    @GetMapping("/systems")
    public ApiResponse<List<CatalogDtos.SystemItem>> systems() {
        return ApiResponse.success(service.systems());
    }

    /**
     * description : 查询分类
     *
     * @return 分类列表
     */
    @GetMapping("/categories/tree")
    public ApiResponse<List<CatalogDtos.CategoryItem>> categories() {
        return ApiResponse.success(service.categories());
    }

    /**
     * description : 分页查询公开组件
     *
     * @param keyword 关键字
     * @param componentType 类型
     * @param systemId 系统主键
     * @param categoryId 分类主键
     * @param pageNo 页码
     * @param pageSize 每页条数
     * @return 分页结果
     */
    @GetMapping("/components")
    public ApiResponse<PageResponse<CatalogDtos.ComponentSummary>> components(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String componentType,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long systemId,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "20") int pageSize) {
        return ApiResponse.success(service.components(keyword, componentType, departmentId, systemId, categoryId, pageNo, pageSize));
    }

    /**
     * description : 查询公开组件详情
     *
     * @param code 组件编码
     * @return 组件详情
     */
    @GetMapping("/components/{code}")
    public ApiResponse<CatalogDtos.ComponentDetail> detail(@PathVariable String code) {
        return ApiResponse.success(service.detail(code));
    }

    /**
     * description : 记录组件浏览
     *
     * @param id 组件主键
     * @return 成功响应
     */
    @PostMapping("/components/{id}/views")
    public ApiResponse<Void> recordView(@PathVariable Long id) {
        service.recordView(id);
        return ApiResponse.success();
    }
}
