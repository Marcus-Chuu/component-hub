package com.company.componenthub.category.infrastructure.mapper;

import com.company.componenthub.category.dto.CategoryDtos;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * description : 组件分类管理的数据访问接口
 */
@Mapper
public interface CategoryMapper {

    /**
     * description : 按用户部门范围和关键字查询分类列表
     *
     * @param admin 是否为管理员
     * @param departmentId 当前用户部门
     * @param keyword 分类名称关键字
     * @return 分类列表
     */
    List<CategoryDtos.CategoryItem> findTree(@Param("admin") boolean admin,
                                             @Param("departmentId") Long departmentId,
                                             @Param("keyword") String keyword);

    /**
     * description : 查询分类详情
     *
     * @param id 分类主键
     * @return 分类详情
     */
    CategoryDtos.CategoryItem findById(@Param("id") Long id);

    /**
     * description : 获取 Oracle 11g 分类序列值
     *
     * @return 分类主键
     */
    Long nextId();

    /**
     * description : 新增组件分类
     *
     * @param id 分类主键
     * @param request 保存参数
     * @param componentType 标准化组件类型
     * @param departmentId 所属部门
     * @param sortNo 排序值
     * @param enabled 启用标识
     * @param visible 前台可见标识
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insert(@Param("id") Long id,
               @Param("request") CategoryDtos.SaveRequest request,
               @Param("componentType") String componentType,
               @Param("departmentId") Long departmentId,
               @Param("sortNo") int sortNo,
               @Param("enabled") int enabled,
               @Param("visible") int visible,
               @Param("userId") Long userId);

    /**
     * description : 使用乐观锁更新组件分类
     *
     * @param id 分类主键
     * @param request 保存参数
     * @param componentType 标准化组件类型
     * @param departmentId 所属部门
     * @param sortNo 排序值
     * @param enabled 启用标识
     * @param visible 前台可见标识
     * @param userId 操作用户
     * @param versionLock 乐观锁版本
     * @return 受影响行数
     */
    int update(@Param("id") Long id,
               @Param("request") CategoryDtos.SaveRequest request,
               @Param("componentType") String componentType,
               @Param("departmentId") Long departmentId,
               @Param("sortNo") int sortNo,
               @Param("enabled") int enabled,
               @Param("visible") int visible,
               @Param("userId") Long userId,
               @Param("versionLock") int versionLock);

    /**
     * description : 查询分类下的组件
     *
     * @param categoryId 分类主键
     * @param keyword 组件关键字
     * @return 组件列表
     */
    List<CategoryDtos.ComponentItem> findComponents(@Param("categoryId") Long categoryId,
                                                     @Param("keyword") String keyword);

    /**
     * description : 检查启用部门是否存在
     *
     * @param departmentId 部门主键
     * @return 部门数量
     */
    int countEnabledDepartment(@Param("departmentId") Long departmentId);

    /**
     * description : 统计分类下未删除的组件数量
     *
     * @param categoryId 分类主键
     * @return 组件数量
     */
    int countComponents(@Param("categoryId") Long categoryId);

    /**
     * description : 逻辑删除组件分类
     *
     * @param id 分类主键
     * @param userId 操作用户
     * @return 受影响行数
     */
    int delete(@Param("id") Long id, @Param("userId") Long userId);
}
