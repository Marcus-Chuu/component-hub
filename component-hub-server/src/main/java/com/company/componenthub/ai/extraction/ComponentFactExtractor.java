package com.company.componenthub.ai.extraction;

/**
 * description : 组件源码静态事实提取器抽象，负责在 LLM 调用前提取 Props/Events/Slots/Methods/CSS/依赖等确定性事实
 */
@FunctionalInterface
public interface ComponentFactExtractor {
    /**
     * description : 从入口源码或打包上下文中提取组件结构化事实
     *
     * @param sourceName 入口文件名或路径（用于判断 Vue/React）
     * @param context 入口源码或 `--- path ---` 分段打包上下文
     * @return 组件事实（永不返回 null）
     */
    ComponentFacts extract(String sourceName, String context);
}
