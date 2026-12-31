package com.company.componenthub.ai.model;

/**
 * description : 大模型访问网关，隔离业务编排与具体 OpenAI 兼容客户端
 */
public interface ModelGateway {
    /** Managed gateways separate queue waiting from execution; legacy/test gateways retain caller deadlines. */
    default boolean managesCallLifecycle() { return false; }
    default java.time.Duration subscriptionTimeout() { return java.time.Duration.ZERO; }
    /**
     * description : 使用默认系统提示词生成结构化结果
     *
     * @param context 组件上下文
     * @param guidance 引导说明
     * @param modelName 模型名称
     * @return 模型文本
     */
    String generate(String context, String guidance, String modelName);

    /**
     * description : 使用指定系统提示词生成结构化结果
     *
     * @param systemPrompt 系统提示词
     * @param context 组件上下文
     * @param guidance 引导说明
     * @param modelName 模型名称
     * @return 模型文本
     */
    default String generateWithSystem(String systemPrompt, String context, String guidance, String modelName) {
        return generate(context, guidance, modelName);
    }

    /** Runtime decisions use a client without repository-reading tools. */
    default String generateRuntimeDecision(String systemPrompt, String context, String modelName) {
        return generateWithSystem(systemPrompt, context, "Select a compatible supplied runtime or stop.", modelName);
    }

    /** Generate a demo from supplied source only, without repository tools. */
    default String generatePreviewDemo(String systemPrompt, String context, String modelName) {
        return generateWithSystem(systemPrompt, context, "Generate a Vue demo SFC referencing the real component.", modelName);
    }

    /**
     * description : 查询模型配置健康状态
     *
     * @return 健康状态
     */
    ModelHealth check();

    /**
     * description : 返回默认模型编码
     *
     * @return 模型编码
     */
    String defaultModelName();

    /**
     * description : 返回启用模型列表
     *
     * @return 模型选项
     */
    java.util.List<ModelOption> models();

    /**
     * description : 模型健康状态
     *
     * @param available 是否可用
     * @param message 说明信息
     */
    record ModelHealth(boolean available, String message) {
    }

    /**
     * description : 模型选项
     *
     * @param code 模型编码
     * @param name 模型名称
     */
    record ModelOption(String code, String name) {
    }
}
