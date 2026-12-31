package com.company.componenthub.component.application;

import com.company.componenthub.common.dto.PageResponse;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.component.dto.CatalogDtos;
import com.company.componenthub.component.infrastructure.mapper.PublicCatalogMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * description : 公开组件目录应用服务
 */
@Service
public class PublicCatalogService {
    /**
     * 目录查询数据访问
     */
    private final PublicCatalogMapper mapper;

    /**
     * 预览服务
     */
    private final ComponentPreviewService previewService;

    /**
     * description : 创建服务
     *
     * @param mapper 目录数据访问接口
     * @param previewService 动态预览服务
     */
    public PublicCatalogService(PublicCatalogMapper mapper, ComponentPreviewService previewService) {
        this.mapper = mapper;
        this.previewService = previewService;
    }

    /**
     * description : 查询可用系统
     *
     * @return 系统列表
     */
    @Transactional(readOnly = true)
    public List<CatalogDtos.SystemItem> systems() {
        return mapper.findSystems();
    }

    /**
     * description : 查询可用部门
     *
     * @return 部门列表
     */
    @Transactional(readOnly = true)
    public List<CatalogDtos.DepartmentItem> departments() {
        return mapper.findDepartments();
    }

    /**
     * description : 查询前台可见分类
     *
     * @return 分类列表
     */
    @Transactional(readOnly = true)
    public List<CatalogDtos.CategoryItem> categories() {
        return mapper.findCategories();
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
    @Transactional(readOnly = true)
    public PageResponse<CatalogDtos.ComponentSummary> components(
            String keyword, String componentType, Long systemId, Long categoryId, int pageNo, int pageSize) {
        return components(keyword, componentType, null, systemId, categoryId, pageNo, pageSize);
    }

    /**
     * description : 分页查询公开组件（支持按部门筛选）
     *
     * @param keyword 关键字
     * @param componentType 类型
     * @param departmentId 部门主键
     * @param systemId 系统主键
     * @param categoryId 分类主键
     * @param pageNo 页码
     * @param pageSize 每页条数
     * @return 分页结果
     */
    @Transactional(readOnly = true)
    public PageResponse<CatalogDtos.ComponentSummary> components(
            String keyword, String componentType, Long departmentId, Long systemId, Long categoryId, int pageNo, int pageSize) {
        int normalizedPageNo = Math.max(pageNo, 1);
        int normalizedPageSize = Math.min(Math.max(pageSize, 1), 100);
        normalizedPageNo = Math.min(normalizedPageNo, Integer.MAX_VALUE / normalizedPageSize);
        int offset = (normalizedPageNo - 1) * normalizedPageSize;
        List<CatalogDtos.ComponentSummary> records = mapper.findComponents(
                normalize(keyword), normalize(componentType), departmentId, systemId, categoryId, offset, normalizedPageSize);
        // 首页未填满或末页有结果时可直接确定总数。空的越界页仍需查询总数。
        long total = records.size() < normalizedPageSize && (offset == 0 || !records.isEmpty())
                ? (long) offset + records.size()
                : mapper.countComponents(normalize(keyword), normalize(componentType), departmentId, systemId, categoryId);
        return new PageResponse<>(records, normalizedPageNo, normalizedPageSize, total);
    }

    /**
     * description : 查询已发布组件详情
     *
     * @param code 组件编码
     * @return 组件详情
     */
    @Transactional(readOnly = true)
    public CatalogDtos.ComponentDetail detail(String code) {
        CatalogDtos.ComponentDetailBase basicInfo = mapper.findComponentByCode(code)
                .orElseThrow(() -> new BusinessException("COMPONENT_404", "组件不存在或尚未发布"));
        return new CatalogDtos.ComponentDetail(
                basicInfo,
                mapper.findProps(basicInfo.id()),
                mapper.findEvents(basicInfo.id()),
                mapper.findSlots(basicInfo.id()),
                mapper.findMethods(basicInfo.id()),
                mapper.findCssVariables(basicInfo.id()),
                mapper.findDependencies(basicInfo.id()),
                mapper.findExamples(basicInfo.id()),
                mapper.findTags(basicInfo.id()),
                mapper.findImages(basicInfo.id()),
                previewService.find(basicInfo.id()));
    }

    /**
     * description : 记录组件浏览量
     *
     * @param id 组件主键
     */
    @Transactional
    public void recordView(Long id) {
        if (mapper.incrementViewCount(id) == 0) {
            throw new BusinessException("COMPONENT_404", "组件不存在或尚未发布");
        }
        mapper.incrementDailyView(id);
    }

    /**
     * description : 规范化可选文本
     *
     * @param value 原始值
     * @return 规范化文本
     */
    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
