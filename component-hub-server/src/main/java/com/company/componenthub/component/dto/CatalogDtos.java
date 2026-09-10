package com.company.componenthub.component.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * description : 公开组件目录响应 DTO 集合
 */
public final class CatalogDtos {
    private CatalogDtos() {
    }

    /**
     * description : 系统选项
     *
     * @param id 主键
     * @param code 系统编码
     * @param name 系统名称
     */
    public record SystemItem(Long id, String code, String name) {
    }

    /**
     * description : 部门选项
     *
     * @param id 主键
     * @param code 部门编码
     * @param name 部门名称
     */
    public record DepartmentItem(Long id, String code, String name) {
    }

    /**
     * description : 分类选项
     *
     * @param id 主键
     * @param code 分类编码
     * @param name 分类名称
     * @param componentType 组件类型
     * @param sortNo 排序号
     */
    public record CategoryItem(Long id, String code, String name, String componentType, Integer sortNo) {
    }

    /**
     * description : 组件列表摘要
     *
     * @param id 主键
     * @param code 组件编码
     * @param name 组件名称
     * @param componentType 组件类型
     * @param categoryName 分类名称
     * @param systemName 系统名称
     * @param versionNo 版本号
     * @param viewCount 浏览量
     * @param updatedAt 更新时间
     */
    public record ComponentSummary(
            Long id,
            String code,
            String name,
            String componentType,
            String categoryName,
            String systemName,
            String versionNo,
            Long viewCount,
            LocalDateTime updatedAt) {
    }

    /**
     * description : 组件详情基础信息
     *
     * @param id 主键
     * @param code 组件编码
     * @param name 组件名称
     * @param componentType 组件类型
     * @param categoryName 分类名称
     * @param systemName 系统名称
     * @param departmentName 部门名称
     * @param maintainerName 维护人
     * @param versionNo 版本号
     * @param status 状态
     * @param summary 摘要
     * @param usageGuide 使用指南
     * @param accessibilityGuide 无障碍指南
     * @param compatibilityGuide 兼容性指南
     * @param viewCount 浏览量
     * @param updatedAt 更新时间
     */
    public record ComponentDetailBase(
            Long id,
            String code,
            String name,
            String componentType,
            String categoryName,
            String systemName,
            String departmentName,
            String maintainerName,
            String versionNo,
            String status,
            String summary,
            String usageGuide,
            String accessibilityGuide,
            String compatibilityGuide,
            Long viewCount,
            LocalDateTime updatedAt) {
    }

    /**
     * description : 公开 Attribute 项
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
    public record ComponentProp(
            Long id,
            String name,
            String description,
            String dataType,
            String defaultValue,
            Integer required,
            String optionalValues,
            String versionNo,
            Integer sortNo) {
    }

    /**
     * description : 公开 Event 项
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
    public record ComponentEvent(
            Long id,
            String name,
            String description,
            String callbackParams,
            String triggerTiming,
            String returnType,
            String versionNo,
            Integer sortNo) {
    }

    /**
     * description : 公开 Slot 项
     *
     * @param id 主键
     * @param name 插槽名
     * @param description 描述
     * @param slotProps 插槽属性
     * @param fallbackContent 回退内容
     * @param versionNo 版本号
     * @param sortNo 排序号
     */
    public record ComponentSlot(Long id, String name, String description, String slotProps, String fallbackContent,
                                String versionNo, Integer sortNo) {
    }

    /**
     * description : 公开 Method 项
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
    public record ComponentMethod(Long id, String name, String description, String methodParams, String returnType,
                                  Integer asyncMethod, String versionNo, Integer sortNo) {
    }

    /**
     * description : 公开 CSS Variable 项
     *
     * @param id 主键
     * @param name 变量名
     * @param description 描述
     * @param defaultValue 默认值
     * @param scopeName 作用域名
     * @param versionNo 版本号
     * @param sortNo 排序号
     */
    public record ComponentCssVariable(Long id, String name, String description, String defaultValue,
                                       String scopeName, String versionNo, Integer sortNo) {
    }

    /**
     * description : 公开依赖项
     *
     * @param id 主键
     * @param packageName 包名
     * @param versionRange 版本范围
     * @param dependencyType 依赖类型
     * @param required 是否必填
     * @param description 描述
     * @param sortNo 排序号
     */
    public record ComponentDependency(Long id, String packageName, String versionRange, String dependencyType,
                                      Integer required, String description, Integer sortNo) {
    }

    /**
     * description : 公开示例项
     *
     * @param id 主键
     * @param title 标题
     * @param framework 框架
     * @param description 描述
     * @param sourceCode 源码
     * @param sortNo 排序号
     */
    public record ComponentExample(
            Long id,
            String title,
            String framework,
            String description,
            String sourceCode,
            Integer sortNo) {
    }

    /**
     * description : 公开组件图片
     *
     * @param id 主键
     * @param originalName 原始文件名
     * @param url 图片地址
     * @param imageType 图片类型
     * @param sortNo 排序号
     */
    public record ComponentImage(Long id, String originalName, String url, String imageType, Integer sortNo) {
    }

    /**
     * description : 受限动态预览源码包
     *
     * @param entryFile 入口文件
     * @param files 源码包
     * @param defaultSlot 默认插槽
     * @param warnings 警告信息
     */
    public record ComponentPreview(String entryFile, Map<String, String> files, String defaultSlot,
                                   List<String> warnings) {
        public ComponentPreview {
            files = files == null ? Map.of() : Map.copyOf(files);
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
        }
    }

    /**
     * description : 完整公开组件详情
     *
     * @param basicInfo 基础信息
     * @param props 属性列表
     * @param events 事件列表
     * @param slots 插槽列表
     * @param methods 方法列表
     * @param cssVariables CSS 变量列表
     * @param dependencies 依赖列表
     * @param examples 示例列表
     * @param tags 标签列表
     * @param images 图片列表
     * @param preview 动态预览
     */
    public record ComponentDetail(
            ComponentDetailBase basicInfo,
            List<ComponentProp> props,
            List<ComponentEvent> events,
            List<ComponentSlot> slots,
            List<ComponentMethod> methods,
            List<ComponentCssVariable> cssVariables,
            List<ComponentDependency> dependencies,
            List<ComponentExample> examples,
            List<String> tags,
            List<ComponentImage> images,
            ComponentPreview preview) {
        public ComponentDetail {
            props = List.copyOf(props);
            events = List.copyOf(events);
            slots = List.copyOf(slots);
            methods = List.copyOf(methods);
            cssVariables = List.copyOf(cssVariables);
            dependencies = List.copyOf(dependencies);
            examples = List.copyOf(examples);
            tags = List.copyOf(tags);
            images = List.copyOf(images);
        }
    }
}
