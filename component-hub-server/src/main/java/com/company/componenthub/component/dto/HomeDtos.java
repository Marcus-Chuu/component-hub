package com.company.componenthub.component.dto;

import java.util.List;

/**
 * description : 首页聚合响应 DTO 集合
 */
public final class HomeDtos {
    private HomeDtos() {
    }

    /**
     * description : 系统组件覆盖率
     *
     * @param systemId 系统主键
     * @param systemCode 系统编码
     * @param systemName 系统名称
     * @param componentCount 组件数量
     */
    public record SystemCoverage(Long systemId, String systemCode, String systemName, Long componentCount) {
    }

    /**
     * description : 首页统计概览
     *
     * @param componentCount 组件总数
     * @param publishedCount 已发布组件数
     * @param systemCount 系统总数
     * @param totalViews 浏览总量
     * @param coverage 覆盖率列表
     */
    public record Overview(long componentCount, long publishedCount, long systemCount, long totalViews,
                           List<SystemCoverage> coverage) {
        public Overview {
            coverage = List.copyOf(coverage);
        }
    }
}
