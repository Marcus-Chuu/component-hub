package com.company.componenthub.ai.model;

import lombok.Getter;
import lombok.Setter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * AI 模型白名单、API Key 池、冷却时间和提示词配置
 */
@Component
@ConfigurationProperties(prefix = "component-hub.ai")
@Getter
@Setter
public class AiModelProperties {
    /**
     * 模型白名单
     */
    private List<ModelOption> models = new ArrayList<>();

    /**
     * API Key 池
     */
    private List<String> apiKeys = new ArrayList<>();

    /**
     * 失败 Key 冷却时间
     */
    private Duration keyCooldown = Duration.ofMinutes(10);

    /**
     * 系统提示词资源路径
     */
    private String systemPromptPath = "classpath:prompt/system-prompt.txt";
    private ModelExecutionProperties execution = new ModelExecutionProperties();

    public void setExecution(ModelExecutionProperties value) { execution = value == null ? new ModelExecutionProperties() : value; }

    /**
     * 设置模型配置
     *
     * @param models 模型配置
     */
    public void setModels(List<ModelOption> models) {
        this.models = models == null ? new ArrayList<>() : models;
    }

    /**
     * 设置 API Key 池
     *
     * @param apiKeys API Key
     */
    public void setApiKeys(List<String> apiKeys) {
        this.apiKeys = apiKeys == null ? new ArrayList<>() : apiKeys;
    }

    /**
     * 设置失败 Key 冷却时间
     *
     * @param keyCooldown 冷却时间
     */
    public void setKeyCooldown(Duration keyCooldown) {
        this.keyCooldown = keyCooldown == null ? Duration.ofMinutes(10) : keyCooldown;
    }

    /**
     * 单个可选模型配置
     */
    @Getter
    @Setter
    public static class ModelOption {
        /**
         * 模型编码
         */
        private String code;

        /**
         * 模型名称
         */
        private String name;

        /**
         * 是否启用
         */
        private boolean enabled = true;
        private int contextWindowTokens = 100_000;
        private int maxInputTokens = 65_000;
        private int maxOutputTokens = 8192;
        private int safetyTokens = 4096;
        private boolean streaming = false;
        private java.util.Map<String, Object> extraBody = new java.util.LinkedHashMap<>();
        private String extraBodyJson = "";

        public void setExtraBodyJson(String value) { extraBodyJson = value == null ? "" : value; }

        public void setExtraBody(java.util.Map<String, Object> value) { extraBody = value == null ? new java.util.LinkedHashMap<>() : new java.util.LinkedHashMap<>(value); }

    }
}
