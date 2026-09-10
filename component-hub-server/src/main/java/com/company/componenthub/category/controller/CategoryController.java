package com.company.componenthub.category.controller;

import com.company.componenthub.category.dto.CategoryDtos;
import com.company.componenthub.category.application.CategoryService;
import com.company.componenthub.common.dto.ApiResponse;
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
 * description : 组件分类管理 HTTP 接口
 */
@RestController
@RequestMapping("/api/admin/categories")
public class CategoryController {
    /**
     * 分类服务
     */
    private final CategoryService service;

    /**
     * description : 创建控制器
     *
     * @param service 分类服务
     */
    public CategoryController(CategoryService service) {
        this.service = service;
    }

    /**
     * description : 查询分类树
     *
     * @param keyword 关键字
     * @return 分类列表
     */
    @GetMapping("/tree")
    public ApiResponse<List<CategoryDtos.CategoryItem>> tree(@RequestParam(required = false) String keyword) {
        return ApiResponse.success(service.tree(keyword));
    }

    /**
     * description : 新增分类
     *
     * @param request 保存参数
     * @return 分类
     */
    @PostMapping
    public ApiResponse<CategoryDtos.CategoryItem> create(@Valid @RequestBody CategoryDtos.SaveRequest request) {
        return ApiResponse.success(service.create(request));
    }

    /**
     * description : 更新分类
     *
     * @param id 分类主键
     * @param request 保存参数
     * @return 分类
     */
    @PutMapping("/{id}")
    public ApiResponse<CategoryDtos.CategoryItem> update(@PathVariable Long id,
                                                         @Valid @RequestBody CategoryDtos.SaveRequest request) {
        return ApiResponse.success(service.update(id, request));
    }

    /**
     * description : 查询分类下组件
     *
     * @param id 分类主键
     * @param keyword 关键字
     * @return 组件列表
     */
    @GetMapping("/{id}/components")
    public ApiResponse<List<CategoryDtos.ComponentItem>> components(@PathVariable Long id,
                                                                    @RequestParam(required = false) String keyword) {
        return ApiResponse.success(service.components(id, keyword));
    }

    /**
     * description : 逻辑删除分类
     *
     * @param id 分类主键
     * @return 成功响应
     */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.success();
    }
}
