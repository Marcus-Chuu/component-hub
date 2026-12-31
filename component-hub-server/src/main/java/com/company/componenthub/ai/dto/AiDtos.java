package com.company.componenthub.ai.dto;

import com.company.componenthub.component.dto.CatalogDtos;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.List;
import com.company.componenthub.component.application.ComponentDependencyType;

/**
 * description : AI 组件解析请求与响应 DTO 集合
 */
public final class AiDtos {
    private AiDtos() {
    }

    /**
     * description : 仓库解析任务请求
     *
     * @param systemId 系统主键
     * @param componentType 组件类型
     * @param branch 分支
     * @param entryPath 入口路径
     * @param guidance 引导说明
     * @param modelName 模型名称
     */
    public record RepositoryTaskRequest(@NotNull Long systemId, @NotBlank String componentType,
                                        String branch, @NotBlank String entryPath, String guidance, String modelName) {
    }

    /**
     * description : 任务创建结果
     *
     * @param taskId 任务主键
     */
    public record TaskCreated(Long taskId) {
    }

    /**
     * description : 前端可选模型
     *
     * @param code 模型编码
     * @param name 模型名称
     */
    public record ModelOption(String code, String name) {
    }

    /**
     * description : AI 页面安全配置，不包含 API Key
     *
     * @param models 模型列表
     * @param defaultModel 默认模型
     * @param maxWaitSeconds 进度连接及断线后轮询使用的等待窗口，不包含凭据
     */
    public record AiConfig(List<ModelOption> models, String defaultModel, long maxWaitSeconds) {
        public AiConfig(List<ModelOption> models, String defaultModel) { this(models, defaultModel, 180); }
    }

    /**
     * description : AI 任务状态
     *
     * @param id 主键
     * @param sourceType 来源类型
     * @param status 状态
     * @param stage 阶段
     * @param progress 进度
     * @param systemId 系统主键
     * @param componentType 组件类型
     * @param entryPath 入口路径
     * @param modelName 模型名称
     * @param errorCode 错误码
     * @param errorMessage 错误信息
     * @param createdAt 创建时间
     * @param updatedAt 更新时间
     */
    public record TaskStatus(Long id, String sourceType, String status, String stage, Integer progress,
                             Long systemId, String componentType, String entryPath, String modelName,
                             String errorCode, String errorMessage, LocalDateTime createdAt,
                             LocalDateTime updatedAt) {
    }

    /**
     * description : AI 生成的 Attribute 草稿
     *
     * @param name 名称
     * @param description 描述
     * @param dataType 数据类型
     * @param defaultValue 默认值
     * @param required 是否必填
     * @param optionalValues 可选值
     * @param versionNo 版本号
     * @param sortNo 排序号
     */
    public record PropDraft(String name, String description, String dataType, String defaultValue,
                            boolean required, String optionalValues, String versionNo, Integer sortNo) {
    }

    /**
     * description : AI 生成的 Event 草稿
     *
     * @param name 名称
     * @param description 描述
     * @param callbackParams 回调参数
     * @param triggerTiming 触发时机
     * @param returnType 返回类型
     * @param versionNo 版本号
     * @param sortNo 排序号
     */
    public record EventDraft(String name, String description, String callbackParams, String triggerTiming,
                             String returnType, String versionNo, Integer sortNo) {
    }

    /**
     * description : AI 生成的 Slot 草稿
     *
     * @param name 名称
     * @param description 描述
     * @param slotProps 插槽属性
     * @param fallbackContent 兜底内容
     * @param versionNo 版本号
     * @param sortNo 排序号
     */
    public record SlotDraft(String name, String description, String slotProps, String fallbackContent,
                            String versionNo, Integer sortNo) {
    }

    /**
     * description : AI 生成的 Method 草稿
     *
     * @param name 名称
     * @param description 描述
     * @param methodParams 方法参数
     * @param returnType 返回类型
     * @param asyncMethod 是否异步
     * @param versionNo 版本号
     * @param sortNo 排序号
     */
    public record MethodDraft(String name, String description, String methodParams, String returnType,
                              boolean asyncMethod, String versionNo, Integer sortNo) {
    }

    /**
     * description : AI 生成的 CSS Variable 草稿
     *
     * @param name 名称
     * @param description 描述
     * @param defaultValue 默认值
     * @param scopeName 作用域名称
     * @param versionNo 版本号
     * @param sortNo 排序号
     */
    public record CssVariableDraft(String name, String description, String defaultValue, String scopeName,
                                   String versionNo, Integer sortNo) {
    }

    /**
     * description : AI 生成的依赖草稿
     *
     * @param packageName 包名
     * @param versionRange 版本范围
     * @param dependencyType 依赖类型
     * @param required 是否必填
     * @param description 描述
     * @param sortNo 排序号
     */
    public record DependencyDraft(String packageName, String versionRange, String dependencyType, boolean required,
                                  String description, Integer sortNo) {
        /** 模型、旧任务和静态解析统一使用草稿可保存的类型，不放宽管理端的写入校验。 */
        public DependencyDraft {
            dependencyType = ComponentDependencyType.normalize(dependencyType, true);
        }
    }

    /**
     * description : AI 生成的示例草稿
     *
     * @param title 标题
     * @param framework 框架
     * @param description 描述
     * @param sourceCode 示例代码
     * @param sortNo 排序号
     */
    public record ExampleDraft(String title, String framework, String description, String sourceCode, Integer sortNo) {
    }

    /**
     * description : AI 生成的完整组件文档草稿
     *
     * @param name 名称
     * @param code 编码
     * @param componentType 组件类型
     * @param summary 摘要
     * @param usageGuide 使用指南
     * @param accessibilityGuide 无障碍指南
     * @param compatibilityGuide 兼容性指南
     * @param tags 标签
     * @param props 属性草稿列表
     * @param events 事件草稿列表
     * @param slots 插槽草稿列表
     * @param methods 方法草稿列表
     * @param cssVariables CSS 变量草稿列表
     * @param dependencies 依赖草稿列表
     * @param examples 示例草稿列表
     * @param preview 预览
     */
    public record ComponentDraft(String name, String code, String componentType, String summary, String usageGuide,
                                 String accessibilityGuide, String compatibilityGuide, List<String> tags,
                                 List<PropDraft> props, List<EventDraft> events, List<SlotDraft> slots,
                                 List<MethodDraft> methods, List<CssVariableDraft> cssVariables,
                                 List<DependencyDraft> dependencies, List<ExampleDraft> examples,
                                 CatalogDtos.ComponentPreview preview, String categoryName) {
        public ComponentDraft(String name, String code, String componentType, String summary, String usageGuide,
                              List<String> tags, List<PropDraft> props, List<EventDraft> events,
                              List<ExampleDraft> examples) {
            this(name, code, componentType, summary, usageGuide, "", "", tags, props, events,
                    List.of(), List.of(), List.of(), List.of(), examples, null, null);
        }

        /**
         * description : 替换组件编码，其余字段保持不变
         *
         * @param newCode 新编码
         * @return 新草稿
         */
        public ComponentDraft withCode(String newCode) {
            return new ComponentDraft(name, newCode, componentType, summary, usageGuide, accessibilityGuide,
                    compatibilityGuide, tags, props, events, slots, methods, cssVariables, dependencies, examples,
                    preview, categoryName);
        }
    }

    /**
     * description : AI 解析任务最终结果
     *
     * @param taskId 任务主键
     * @param draft 草稿
     * @param sourceType 来源类型
     * @param sourceSummary 来源摘要
     * @param confidence 置信度
     * @param warnings 警告
     * @param generationMode 生成模式
     * @param modelName 模型名称
     */
    public record TaskResult(Long taskId, ComponentDraft draft, String sourceType, String sourceSummary,
                             Double confidence, List<String> warnings, String generationMode, String modelName) {
    }

    /**
     * description : SSE 进度事件
     *
     * @param type 事件类型
     * @param stage 阶段
     * @param progress 进度
     * @param message 消息
     */
    public record ProgressEvent(String type, String stage, Integer progress, String message) {
    }
}
