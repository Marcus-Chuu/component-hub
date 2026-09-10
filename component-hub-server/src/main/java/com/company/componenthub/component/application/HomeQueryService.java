package com.company.componenthub.component.application;

import com.company.componenthub.component.dto.CatalogDtos;
import com.company.componenthub.component.dto.HomeDtos;
import com.company.componenthub.component.infrastructure.mapper.PublicCatalogMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * description : 首页数据聚合查询服务
 */
@Service
public class HomeQueryService {
    /**
     * 目录查询数据访问
     */
    private final PublicCatalogMapper mapper;

    /**
     * description : 创建服务
     *
     * @param mapper 公开目录数据访问接口
     */
    public HomeQueryService(PublicCatalogMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * description : 查询首页统计与系统覆盖率
     *
     * @return 首页概览
     */
    @Transactional(readOnly = true)
    public HomeDtos.Overview overview() {
        return new HomeDtos.Overview(
                mapper.countAllComponents(),
                mapper.countPublishedComponents(),
                mapper.countEnabledSystems(),
                mapper.sumPublishedViews(),
                mapper.findTopCoverage());
    }

    /**
     * description : 查询最近更新组件
     *
     * @param limit 数量
     * @return 组件列表
     */
    @Transactional(readOnly = true)
    public List<CatalogDtos.ComponentSummary> recent(int limit) {
        return mapper.findRecent(normalizeLimit(limit));
    }

    /**
     * description : 查询热门组件
     *
     * @param limit 数量
     * @return 组件列表
     */
    @Transactional(readOnly = true)
    public List<CatalogDtos.ComponentSummary> hot(int limit) {
        return mapper.findHot(normalizeLimit(limit));
    }

    /**
     * description : 规范化列表数量
     *
     * @param limit 请求数量
     * @return 安全数量
     */
    private int normalizeLimit(int limit) {
        return Math.min(Math.max(limit, 3), 10);
    }
}
