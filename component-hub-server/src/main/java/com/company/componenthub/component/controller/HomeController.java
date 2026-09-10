package com.company.componenthub.component.controller;

import com.company.componenthub.common.dto.ApiResponse;
import com.company.componenthub.component.dto.CatalogDtos;
import com.company.componenthub.component.dto.HomeDtos;
import com.company.componenthub.component.application.HomeQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * description : 首页聚合查询 HTTP 接口
 */
@RestController
@RequestMapping("/api/home")
public class HomeController {
    /**
     * 首页查询服务
     */
    private final HomeQueryService service;

    /**
     * description : 创建控制器
     *
     * @param service 首页查询服务
     */
    public HomeController(HomeQueryService service) {
        this.service = service;
    }

    /**
     * description : 查询首页概览
     *
     * @return 概览
     */
    @GetMapping("/overview")
    public ApiResponse<HomeDtos.Overview> overview() {
        return ApiResponse.success(service.overview());
    }

    /**
     * description : 查询最近更新组件
     *
     * @param limit 数量
     * @return 组件列表
     */
    @GetMapping("/recent-components")
    public ApiResponse<List<CatalogDtos.ComponentSummary>> recent(@RequestParam(defaultValue = "5") int limit) {
        return ApiResponse.success(service.recent(limit));
    }

    /**
     * description : 查询热门组件
     *
     * @param limit 数量
     * @return 组件列表
     */
    @GetMapping("/hot-components")
    public ApiResponse<List<CatalogDtos.ComponentSummary>> hot(@RequestParam(defaultValue = "5") int limit) {
        return ApiResponse.success(service.hot(limit));
    }
}
