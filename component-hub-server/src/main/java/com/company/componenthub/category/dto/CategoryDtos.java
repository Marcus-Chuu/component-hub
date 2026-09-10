package com.company.componenthub.category.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

/**
 * description : 分类管理请求与响应 DTO 集合
 */
public final class CategoryDtos {
    private CategoryDtos() {
    }

    /**
     * description : 分类详情
     *
     * @param id 分类主键
     * @param code 分类编码
     * @param name 分类名称
     * @param componentType 组件类型
     * @param departmentId 部门主键
     * @param departmentName 部门名称
     * @param sortNo 排序值
     * @param enabled 启用标识
     * @param visible 前台可见标识
     * @param iconName 图标名称
     * @param remark 备注
     * @param componentCount 组件数量
     * @param versionLock 乐观锁版本
     */
    public record CategoryItem(Long id, String code, String name, String componentType, Long departmentId,
                               String departmentName, Integer sortNo, boolean enabled, boolean visible,
                               String iconName, String remark, Long componentCount, Integer versionLock) {
    }

    /**
     * description : 分类保存请求
     *
     * @param name 分类名称
     * @param code 分类编码
     * @param componentType 组件类型
     * @param departmentId 部门主键
     * @param sortNo 排序值
     * @param enabled 启用标识
     * @param visible 前台可见标识
     * @param iconName 图标名称
     * @param remark 备注
     * @param versionLock 乐观锁版本
     */
    public record SaveRequest(@NotBlank @Size(max = 128) String name,
                              @NotBlank @Size(max = 64) String code,
                              @NotBlank String componentType,
                              @NotNull Long departmentId,
                              Integer sortNo,
                              boolean enabled,
                              boolean visible,
                              @Size(max = 128) String iconName,
                              @Size(max = 1000) String remark,
                              Integer versionLock) {
    }

    /**
     * description : 分类下组件摘要
     *
     * @param id 组件主键
     * @param code 组件编码
     * @param name 组件名称
     * @param versionNo 版本号
     * @param status 状态
     * @param updatedAt 更新时间
     */
    public record ComponentItem(Long id, String code, String name, String versionNo, String status,
                                LocalDateTime updatedAt) {
    }
}
