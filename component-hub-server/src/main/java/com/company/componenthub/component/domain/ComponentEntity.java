package com.company.componenthub.component.domain;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;

import java.time.LocalDateTime;

/**
 * description : MyBatis-Flex 组件主表实体，供简单 QueryWrapper 场景复用
 */
@Table("COMPONENT")
public class ComponentEntity {
    /**
     * 主键
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 组件编码
     */
    private String code;

    /**
     * 组件名称
     */
    private String name;

    /**
     * 组件类型
     */
    private String componentType;

    /**
     * 分类主键
     */
    private Long categoryId;

    /**
     * 系统主键
     */
    private Long systemId;

    /**
     * 部门主键
     */
    private Long deptId;

    /**
     * 版本号
     */
    private String versionNo;

    /**
     * 状态
     */
    private String status;

    /**
     * 摘要
     */
    private String summary;

    /**
     * 使用指南
     */
    private String usageGuide;

    /**
     * 浏览量
     */
    private Long viewCount;

    /**
     * 更新时间
     */
    private LocalDateTime updatedAt;

    /**
     * 删除标记
     */
    private Integer deleted;

    /**
     * description : 返回主键
     *
     * @return 主键
     */
    public Long getId() {
        return id;
    }

    /**
     * description : 设置主键
     *
     * @param id 主键
     */
    public void setId(Long id) {
        this.id = id;
    }

    /**
     * description : 返回组件编码
     *
     * @return 编码
     */
    public String getCode() {
        return code;
    }

    /**
     * description : 设置组件编码
     *
     * @param code 编码
     */
    public void setCode(String code) {
        this.code = code;
    }

    /**
     * description : 返回组件名称
     *
     * @return 名称
     */
    public String getName() {
        return name;
    }

    /**
     * description : 设置组件名称
     *
     * @param name 名称
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * description : 返回组件类型
     *
     * @return 类型
     */
    public String getComponentType() {
        return componentType;
    }

    /**
     * description : 设置组件类型
     *
     * @param componentType 类型
     */
    public void setComponentType(String componentType) {
        this.componentType = componentType;
    }

    /**
     * description : 返回分类主键
     *
     * @return 分类主键
     */
    public Long getCategoryId() {
        return categoryId;
    }

    /**
     * description : 设置分类主键
     *
     * @param categoryId 分类主键
     */
    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    /**
     * description : 返回系统主键
     *
     * @return 系统主键
     */
    public Long getSystemId() {
        return systemId;
    }

    /**
     * description : 设置系统主键
     *
     * @param systemId 系统主键
     */
    public void setSystemId(Long systemId) {
        this.systemId = systemId;
    }

    /**
     * description : 返回部门主键
     *
     * @return 部门主键
     */
    public Long getDeptId() {
        return deptId;
    }

    /**
     * description : 设置部门主键
     *
     * @param deptId 部门主键
     */
    public void setDeptId(Long deptId) {
        this.deptId = deptId;
    }

    /**
     * description : 返回版本号
     *
     * @return 版本号
     */
    public String getVersionNo() {
        return versionNo;
    }

    /**
     * description : 设置版本号
     *
     * @param versionNo 版本号
     */
    public void setVersionNo(String versionNo) {
        this.versionNo = versionNo;
    }

    /**
     * description : 返回状态
     *
     * @return 状态
     */
    public String getStatus() {
        return status;
    }

    /**
     * description : 设置状态
     *
     * @param status 状态
     */
    public void setStatus(String status) {
        this.status = status;
    }

    /**
     * description : 返回摘要
     *
     * @return 摘要
     */
    public String getSummary() {
        return summary;
    }

    /**
     * description : 设置摘要
     *
     * @param summary 摘要
     */
    public void setSummary(String summary) {
        this.summary = summary;
    }

    /**
     * description : 返回使用指南
     *
     * @return 使用指南
     */
    public String getUsageGuide() {
        return usageGuide;
    }

    /**
     * description : 设置使用指南
     *
     * @param usageGuide 使用指南
     */
    public void setUsageGuide(String usageGuide) {
        this.usageGuide = usageGuide;
    }

    /**
     * description : 返回浏览量
     *
     * @return 浏览量
     */
    public Long getViewCount() {
        return viewCount;
    }

    /**
     * description : 设置浏览量
     *
     * @param viewCount 浏览量
     */
    public void setViewCount(Long viewCount) {
        this.viewCount = viewCount;
    }

    /**
     * description : 返回更新时间
     *
     * @return 更新时间
     */
    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    /**
     * description : 设置更新时间
     *
     * @param updatedAt 更新时间
     */
    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    /**
     * description : 返回删除标记
     *
     * @return 删除标记
     */
    public Integer getDeleted() {
        return deleted;
    }

    /**
     * description : 设置删除标记
     *
     * @param deleted 删除标记
     */
    public void setDeleted(Integer deleted) {
        this.deleted = deleted;
    }
}
