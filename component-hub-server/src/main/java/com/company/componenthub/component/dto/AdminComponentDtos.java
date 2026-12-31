package com.company.componenthub.component.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

/**
 * description : 后台组件维护请求与响应 DTO 集合
 */
public final class AdminComponentDtos {
    private AdminComponentDtos() {
    }

    /**
     * description : 组件基础信息
     *
     * @param name 组件名称
     * @param code 组件英文名
     * @param componentType 组件类型
     * @param categoryId 分类主键
     * @param systemId 系统主键
     * @param departmentId 部门主键
     * @param maintainerName 维护人
     * @param versionNo 版本号
     * @param tags 标签
     * @param summary 摘要
     * @param usageGuide 使用指南
     * @param accessibilityGuide 无障碍指南
     * @param compatibilityGuide 兼容性指南
     */
    public record BasicInfo(
            @NotBlank @Size(max = 128) String name,
            @NotBlank @Size(max = 128) String code,
            String componentType,
            Long categoryId,
            Long systemId,
            Long departmentId,
            String maintainerName,
            String versionNo,
            List<String> tags,
            @Size(max = 2000) String summary,
            String usageGuide,
            String accessibilityGuide,
            String compatibilityGuide) {
    }

    /** 属性、事件、插槽等以名称和排序保存的文档条目，供统一的持久化遍历使用。 */
    public interface NamedItem {
        /** 返回条目名称，空白名称不会持久化。 */
        String name();
        /** 返回可选排序值，缺省时使用条目原始位置。 */
        Integer sortNo();
    }

    /**
     * description : Attribute 文档项
     *
     * @param id 主键
     * @param name 属性名
     * @param description 描述
     * @param dataType 数据类型
     * @param defaultValue 默认值
     * @param required 是否必填
     * @param optionalValues 可选值
     * @param versionNo 版本号
     * @param sortNo 排序号
     */
    public record PropItem(Long id, String name, String description, String dataType, String defaultValue,
                           boolean required, String optionalValues, String versionNo, Integer sortNo) implements NamedItem {
    }

    /**
     * description : Event 文档项
     *
     * @param id 主键
     * @param name 事件名
     * @param description 描述
     * @param callbackParams 回调参数
     * @param triggerTiming 触发时机
     * @param returnType 返回类型
     * @param versionNo 版本号
     * @param sortNo 排序号
     */
    public record EventItem(Long id, String name, String description, String callbackParams, String triggerTiming,
                            String returnType, String versionNo, Integer sortNo) implements NamedItem {
    }

    /**
     * description : Slot 文档项
     *
     * @param id 主键
     * @param name 插槽名
     * @param description 描述
     * @param slotProps 插槽属性
     * @param fallbackContent 回退内容
     * @param versionNo 版本号
     * @param sortNo 排序号
     */
    public record SlotItem(Long id, String name, String description, String slotProps, String fallbackContent,
                           String versionNo, Integer sortNo) implements NamedItem {
    }

    /**
     * description : Method 文档项
     *
     * @param id 主键
     * @param name 方法名
     * @param description 描述
     * @param methodParams 方法参数
     * @param returnType 返回类型
     * @param asyncMethod 是否异步
     * @param versionNo 版本号
     * @param sortNo 排序号
     */
    public record MethodItem(Long id, String name, String description, String methodParams, String returnType,
                             boolean asyncMethod, String versionNo, Integer sortNo) implements NamedItem {
    }

    /**
     * description : CSS Variable 文档项
     *
     * @param id 主键
     * @param name 变量名
     * @param description 描述
     * @param defaultValue 默认值
     * @param scopeName 作用域名
     * @param versionNo 版本号
     * @param sortNo 排序号
     */
    public record CssVariableItem(Long id, String name, String description, String defaultValue, String scopeName,
                                  String versionNo, Integer sortNo) implements NamedItem {
    }

    /**
     * description : 依赖文档项
     *
     * @param id 主键
     * @param packageName 包名
     * @param versionRange 版本范围
     * @param dependencyType 依赖类型
     * @param required 是否必填
     * @param description 描述
     * @param sortNo 排序号
     */
    public record DependencyItem(Long id, String packageName, String versionRange, String dependencyType,
                                 boolean required, String description, Integer sortNo) {
    }

    /**
     * description : 示例代码项
     *
     * @param id 主键
     * @param title 标题
     * @param framework 框架
     * @param description 描述
     * @param sourceCode 源码
     * @param sortNo 排序号
     */
    public record ExampleItem(Long id, String title, String framework, String description, String sourceCode,
                              Integer sortNo) {
    }

    /**
     * description : 组件聚合保存请求
     *
     * @param basicInfo 基础信息
     * @param props 属性列表
     * @param events 事件列表
     * @param slots 插槽列表
     * @param methods 方法列表
     * @param cssVariables CSS 变量列表
     * @param dependencies 依赖列表
     * @param examples 示例列表
     * @param imageIds 文件主键列表
     * @param versionLock 乐观锁版本
     * @param preview 动态预览
     */
    public record SaveRequest(@NotNull @Valid BasicInfo basicInfo, List<PropItem> props, List<EventItem> events,
                              List<SlotItem> slots, List<MethodItem> methods, List<CssVariableItem> cssVariables,
                              List<DependencyItem> dependencies, List<ExampleItem> examples, List<Long> imageIds,
                              Integer versionLock, CatalogDtos.ComponentPreview preview) {
    }

    /**
     * description : 组件保存响应
     *
     * @param id 主键
     * @param code 组件英文名
     * @param status 状态
     * @param versionLock 乐观锁版本
     */
    public record SaveResponse(Long id, String code, String status, Integer versionLock) {
    }

    /**
     * description : 组件发布请求
     *
     * @param versionLock 乐观锁版本
     */
    public record PublishRequest(@NotNull Integer versionLock) {
    }

    /**
     * description : 后台组件列表项
     *
     * @param id 主键
     * @param code 组件英文名
     * @param name 组件名称
     * @param componentType 组件类型
     * @param categoryName 分类名称
     * @param systemName 系统名称
     * @param departmentName 部门名称
     * @param versionNo 版本号
     * @param status 状态
     * @param versionLock 乐观锁版本
     * @param updatedAt 更新时间
     */
    public record ListItem(Long id, String code, String name, String componentType, String categoryName,
                           String systemName, String departmentName, String versionNo, String status,
                           Integer versionLock, LocalDateTime updatedAt) {
    }

    /**
     * description : 组件图片项
     *
     * @param id 主键
     * @param originalName 原始文件名
     * @param url 图片地址
     * @param imageType 图片类型
     * @param sortNo 排序号
     */
    public record ImageItem(Long id, String originalName, String url, String imageType, Integer sortNo) {
    }

    /**
     * description : 组件聚合编辑详情
     *
     * @param id 主键
     * @param status 状态
     * @param versionLock 乐观锁版本
     * @param basicInfo 基础信息
     * @param props 属性列表
     * @param events 事件列表
     * @param slots 插槽列表
     * @param methods 方法列表
     * @param cssVariables CSS 变量列表
     * @param dependencies 依赖列表
     * @param examples 示例列表
     * @param images 图片列表
     * @param preview 动态预览
     */
    public record EditDetail(Long id, String status, Integer versionLock, BasicInfo basicInfo,
                             List<PropItem> props, List<EventItem> events, List<SlotItem> slots,
                             List<MethodItem> methods, List<CssVariableItem> cssVariables,
                             List<DependencyItem> dependencies, List<ExampleItem> examples, List<ImageItem> images,
                             CatalogDtos.ComponentPreview preview) {
    }
}
