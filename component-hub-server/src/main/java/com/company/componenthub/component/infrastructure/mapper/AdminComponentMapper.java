package com.company.componenthub.component.infrastructure.mapper;

import com.company.componenthub.component.dto.AdminComponentDtos;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * description : 后台组件维护的数据访问接口，集中管理组件聚合及其子项的持久化
 */
@Mapper
public interface AdminComponentMapper {


    /**
     * description : 从 Oracle 序列取得组件主键
     * @return 非空组件主键
     */
    Long nextComponentId();

    /**
     * description : 按权限范围和筛选条件查询组件列表
     *
     * @param admin 是否管理员
     * @param departmentId 部门主键
     * @param keyword 大写搜索词
     * @param status 状态
     * @return 组件列表
     */
    List<AdminComponentDtos.ListItem> findList(@Param("admin") boolean admin,
                                               @Param("departmentId") Long departmentId,
                                               @Param("keyword") String keyword,
                                               @Param("status") String status);

    /**
     * description : 查询组件基础持久化数据
     *
     * @param id 组件主键
     * @return 组件行，不存在时返回 null
     */
    ComponentRow findComponent(@Param("id") Long id);

    /**
     * description : 新增组件主记录
     *
     * @param id 非空组件主键
     * @param info 基础信息
     * @param searchText 搜索文本
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insertComponent(@Param("id") Long id,
                        @Param("info") AdminComponentDtos.BasicInfo info,
                        @Param("searchText") String searchText,
                        @Param("userId") Long userId);

    /**
     * description : 按乐观锁更新组件主记录
     *
     * @param id 组件主键
     * @param info 基础信息
     * @param searchText 搜索文本
     * @param userId 操作用户
     * @param versionLock 版本号
     * @return 受影响行数
     */
    int updateComponent(@Param("id") Long id,
                        @Param("info") AdminComponentDtos.BasicInfo info,
                        @Param("searchText") String searchText,
                        @Param("userId") Long userId,
                        @Param("versionLock") Integer versionLock);

    /**
     * description : 发布组件
     *
     * @param id 组件主键
     * @param userId 操作用户
     * @param versionLock 版本号
     * @return 受影响行数
     */
    int publish(@Param("id") Long id, @Param("userId") Long userId, @Param("versionLock") Integer versionLock);

    /**
     * description : 逻辑删除组件
     *
     * @param id 组件主键
     * @param userId 操作用户
     * @return 受影响行数
     */
    int logicalDelete(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * description : 查询组件标签
     *
     * @param componentId 组件主键
     * @return 标签名称
     */
    List<String> findTags(@Param("componentId") Long componentId);

    /**
     * description : 查询 Attributes
     *
     * @param componentId 组件主键
     * @return 属性项
     */
    List<AdminComponentDtos.PropItem> findProps(@Param("componentId") Long componentId);

    /**
     * description : 查询 Events
     *
     * @param componentId 组件主键
     * @return 事件项
     */
    List<AdminComponentDtos.EventItem> findEvents(@Param("componentId") Long componentId);

    /**
     * description : 查询 Slots
     *
     * @param componentId 组件主键
     * @return 插槽项
     */
    List<AdminComponentDtos.SlotItem> findSlots(@Param("componentId") Long componentId);

    /**
     * description : 查询 Methods
     *
     * @param componentId 组件主键
     * @return 方法项
     */
    List<AdminComponentDtos.MethodItem> findMethods(@Param("componentId") Long componentId);

    /**
     * description : 查询 CSS Variables
     *
     * @param componentId 组件主键
     * @return CSS 变量项
     */
    List<AdminComponentDtos.CssVariableItem> findCssVariables(@Param("componentId") Long componentId);

    /**
     * description : 查询 Dependencies
     *
     * @param componentId 组件主键
     * @return 依赖项
     */
    List<AdminComponentDtos.DependencyItem> findDependencies(@Param("componentId") Long componentId);

    /**
     * description : 查询 Examples
     *
     * @param componentId 组件主键
     * @return 示例项
     */
    List<AdminComponentDtos.ExampleItem> findExamples(@Param("componentId") Long componentId);

    /**
     * description : 查询组件图片
     *
     * @param componentId 组件主键
     * @return 图片项
     */
    List<AdminComponentDtos.ImageItem> findImages(@Param("componentId") Long componentId);

    /**
     * description : 删除组件全部结构化文档子项
     *
     * @param componentId 组件主键
     */
    void deleteChildren(@Param("componentId") Long componentId);

    /**
     * description : 新增 Attribute，主键由 XML 中序列显式生成
     *
     * @param componentId 组件主键
     * @param item 属性项
     * @param sortNo 排序号
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insertProp(@Param("componentId") Long componentId, @Param("item") AdminComponentDtos.PropItem item,
                   @Param("sortNo") Integer sortNo, @Param("userId") Long userId);

    /**
     * description : 新增 Event，主键由 XML 中序列显式生成
     *
     * @param componentId 组件主键
     * @param item 事件项
     * @param sortNo 排序号
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insertEvent(@Param("componentId") Long componentId, @Param("item") AdminComponentDtos.EventItem item,
                    @Param("sortNo") Integer sortNo, @Param("userId") Long userId);

    /**
     * description : 新增 Slot，主键由 XML 中序列显式生成
     *
     * @param componentId 组件主键
     * @param item 插槽项
     * @param sortNo 排序号
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insertSlot(@Param("componentId") Long componentId, @Param("item") AdminComponentDtos.SlotItem item,
                   @Param("sortNo") Integer sortNo, @Param("userId") Long userId);

    /**
     * description : 新增 Method，主键由 XML 中序列显式生成
     *
     * @param componentId 组件主键
     * @param item 方法项
     * @param sortNo 排序号
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insertMethod(@Param("componentId") Long componentId, @Param("item") AdminComponentDtos.MethodItem item,
                     @Param("sortNo") Integer sortNo, @Param("userId") Long userId);

    /**
     * description : 新增 CSS Variable，主键由 XML 中序列显式生成
     *
     * @param componentId 组件主键
     * @param item CSS 变量项
     * @param sortNo 排序号
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insertCssVariable(@Param("componentId") Long componentId, @Param("item") AdminComponentDtos.CssVariableItem item,
                          @Param("sortNo") Integer sortNo, @Param("userId") Long userId);

    /**
     * description : 新增 Dependency，主键由 XML 中序列显式生成
     *
     * @param componentId 组件主键
     * @param item 依赖项
     * @param dependencyType 依赖类型
     * @param sortNo 排序号
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insertDependency(@Param("componentId") Long componentId, @Param("item") AdminComponentDtos.DependencyItem item,
                         @Param("dependencyType") String dependencyType, @Param("sortNo") Integer sortNo,
                         @Param("userId") Long userId);

    /**
     * description : 新增 Example，主键由 XML 中序列显式生成
     *
     * @param componentId 组件主键
     * @param item 示例项
     * @param framework 框架
     * @param sortNo 排序号
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insertExample(@Param("componentId") Long componentId, @Param("item") AdminComponentDtos.ExampleItem item,
                      @Param("framework") String framework, @Param("sortNo") Integer sortNo,
                      @Param("userId") Long userId);

    /**
     * description : 不存在时新增标签，新增分支显式写入序列主键
     *
     * @param name 标签名
     * @param userId 操作用户
     * @return 受影响行数
     */
    int mergeTag(@Param("name") String name, @Param("userId") Long userId);

    /**
     * description : 新增组件标签关系，显式写入关系主键
     *
     * @param componentId 组件主键
     * @param tagName 标签名
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insertTagRelation(@Param("componentId") Long componentId, @Param("tagName") String tagName,
                          @Param("userId") Long userId);

    /**
     * description : 新增组件图片关系，显式写入关系主键
     *
     * @param componentId 组件主键
     * @param fileId 文件主键
     * @param imageType 图片类型
     * @param sortNo 排序号
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insertImage(@Param("componentId") Long componentId, @Param("fileId") Long fileId,
                    @Param("imageType") String imageType, @Param("sortNo") Integer sortNo,
                    @Param("userId") Long userId);

    /**
     * description : 校验系统与部门关系
     *
     * @param systemId 系统主键
     * @param departmentId 部门主键
     * @return 匹配数
     */
    int countEnabledSystem(@Param("systemId") Long systemId, @Param("departmentId") Long departmentId);

    /**
     * description : 校验分类、部门和组件类型关系
     *
     * @param categoryId 分类主键
     * @param departmentId 部门主键
     * @param componentType 组件类型
     * @return 匹配数
     */
    int countEnabledCategory(@Param("categoryId") Long categoryId, @Param("departmentId") Long departmentId,
                             @Param("componentType") String componentType);

    /**
     * description : 组件主记录持久化投影
     *
     * @param id 主键
     * @param code 英文编码
     * @param name 中文名称
     * @param componentType 组件类型
     * @param categoryId 分类主键
     * @param systemId 系统主键
     * @param departmentId 部门主键
     * @param maintainerName 维护人
     * @param versionNo 版本号
     * @param status 状态
     * @param summary 摘要
     * @param usageGuide 使用指南
     * @param accessibilityGuide 无障碍指南
     * @param compatibilityGuide 兼容性指南
     * @param versionLock 乐观锁版本
     */
    record ComponentRow(Long id, String code, String name, String componentType, Long categoryId, Long systemId,
                        Long departmentId, String maintainerName, String versionNo, String status, String summary,
                        String usageGuide, String accessibilityGuide, String compatibilityGuide, Integer versionLock) {
    }
}
