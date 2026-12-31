package com.company.componenthub.component.infrastructure.mapper;

import com.company.componenthub.component.dto.CatalogDtos;
import com.company.componenthub.component.dto.HomeDtos;
import com.company.componenthub.component.domain.ComponentEntity;
import com.mybatisflex.core.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;

/**
 * description : 公开组件目录与首页统计的数据访问接口，复杂查询统一定义在 Mapper XML 中
 */
@Mapper
public interface PublicCatalogMapper extends BaseMapper<ComponentEntity> {

    /**
     * description : 查询启用部门
     *
     * @return 部门列表
     */
    List<CatalogDtos.DepartmentItem> findDepartments();

    /**
     * description : 查询启用业务系统
     *
     * @return 业务系统列表
     */
    List<CatalogDtos.SystemItem> findSystems();

    /**
     * description : 查询前台可见的启用分类
     *
     * @return 分类列表
     */
    List<CatalogDtos.CategoryItem> findCategories();

    /**
     * description : 使用 Oracle 11g 双层 rownum 分页查询已发布组件
     *
     * @param keyword 搜索关键字
     * @param componentType 组件类型
     * @param systemId 系统主键
     * @param categoryId 分类主键
     * @param offset 起始偏移量
     * @param pageSize 每页数量
     * @return 组件摘要列表
     */
    List<CatalogDtos.ComponentSummary> findComponents(
            @Param("keyword") String keyword,
            @Param("componentType") String componentType,
            @Param("departmentId") Long departmentId,
            @Param("systemId") Long systemId,
            @Param("categoryId") Long categoryId,
            @Param("offset") int offset,
            @Param("pageSize") int pageSize);

    /**
     * description : 统计符合公开目录筛选条件的组件数量
     *
     * @param keyword 搜索关键字
     * @param componentType 组件类型
     * @param departmentId 部门主键
     * @param systemId 系统主键
     * @param categoryId 分类主键
     * @return 组件总数
     */
    long countComponents(
            @Param("keyword") String keyword,
            @Param("componentType") String componentType,
            @Param("departmentId") Long departmentId,
            @Param("systemId") Long systemId,
            @Param("categoryId") Long categoryId);

    /**
     * description : 根据英文编码查询已发布组件基础详情
     *
     * @param code 组件编码
     * @return 组件详情
     */
    Optional<CatalogDtos.ComponentDetailBase> findComponentByCode(@Param("code") String code);

    /**
     * description : 查询组件 Attributes
     *
     * @param componentId 组件主键
     * @return 属性列表
     */
    List<CatalogDtos.ComponentProp> findProps(@Param("componentId") Long componentId);

    /**
     * description : 查询组件 Events
     *
     * @param componentId 组件主键
     * @return 事件列表
     */
    List<CatalogDtos.ComponentEvent> findEvents(@Param("componentId") Long componentId);

    /**
     * description : 查询组件 Slots
     *
     * @param componentId 组件主键
     * @return 插槽列表
     */
    List<CatalogDtos.ComponentSlot> findSlots(@Param("componentId") Long componentId);

    /**
     * description : 查询组件 Methods
     *
     * @param componentId 组件主键
     * @return 方法列表
     */
    List<CatalogDtos.ComponentMethod> findMethods(@Param("componentId") Long componentId);

    /**
     * description : 查询组件 CSS Variables
     *
     * @param componentId 组件主键
     * @return CSS 变量列表
     */
    List<CatalogDtos.ComponentCssVariable> findCssVariables(@Param("componentId") Long componentId);

    /**
     * description : 查询组件依赖
     *
     * @param componentId 组件主键
     * @return 依赖列表
     */
    List<CatalogDtos.ComponentDependency> findDependencies(@Param("componentId") Long componentId);

    /**
     * description : 查询组件示例
     *
     * @param componentId 组件主键
     * @return 示例列表
     */
    List<CatalogDtos.ComponentExample> findExamples(@Param("componentId") Long componentId);

    /**
     * description : 查询组件标签
     *
     * @param componentId 组件主键
     * @return 标签列表
     */
    List<String> findTags(@Param("componentId") Long componentId);

    /**
     * description : 查询组件图片
     *
     * @param componentId 组件主键
     * @return 图片列表
     */
    List<CatalogDtos.ComponentImage> findImages(@Param("componentId") Long componentId);

    /**
     * description : 统计全部未删除组件
     *
     * @return 组件总数
     */
    long countAllComponents();

    /**
     * description : 统计已发布组件
     *
     * @return 已发布组件数
     */
    long countPublishedComponents();

    /**
     * description : 统计启用业务系统
     *
     * @return 启用系统数
     */
    long countEnabledSystems();

    /**
     * description : 汇总已发布组件浏览次数
     *
     * @return 浏览总数
     */
    long sumPublishedViews();

    /**
     * description : 查询组件覆盖率最高的三个系统
     *
     * @return 系统覆盖率列表
     */
    List<HomeDtos.SystemCoverage> findTopCoverage();

    /**
     * description : 查询最近更新组件
     *
     * @param limit 返回数量
     * @return 组件列表
     */
    List<CatalogDtos.ComponentSummary> findRecent(@Param("limit") int limit);

    /**
     * description : 查询热门组件
     *
     * @param limit 返回数量
     * @return 组件列表
     */
    List<CatalogDtos.ComponentSummary> findHot(@Param("limit") int limit);

    /**
     * description : 增加组件累计浏览次数
     *
     * @param id 组件主键
     * @return 受影响行数
     */
    int incrementViewCount(@Param("id") Long id);

    /**
     * description : 累加组件每日浏览次数
     *
     * @param id 组件主键
     * @return 受影响行数
     */
    int incrementDailyView(@Param("id") Long id);
}
