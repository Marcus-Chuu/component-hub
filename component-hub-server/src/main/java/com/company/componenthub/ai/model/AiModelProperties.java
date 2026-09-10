package com.company.componenthub.ai.model;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * description : AI 模型白名单、API Key 池、冷却时间和提示词配置
 */
@Component
@ConfigurationProperties(prefix = "component-hub.ai")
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

    /**
     * description : 返回模型配置
     *
     * @return 模型配置
     */
    public List<ModelOption> getModels() {
        return models;
    }

    /**
     * description : 设置模型配置
     *
     * @param models 模型配置
     */
    public void setModels(List<ModelOption> models) {
        this.models = models == null ? new ArrayList<>() : models;
    }

    /**
     * description : 返回 API Key 池
     *
     * @return API Key
     */
    public List<String> getApiKeys() {
        return apiKeys;
    }

    /**
     * description : 设置 API Key 池
     *
     * @param apiKeys API Key
     */
    public void setApiKeys(List<String> apiKeys) {
        this.apiKeys = apiKeys == null ? new ArrayList<>() : apiKeys;
    }

    /**
     * description : 返回失败 Key 冷却时间
     *
     * @return 冷却时间
     */
    public Duration getKeyCooldown() {
        return keyCooldown;
    }

    /**
     * description : 设置失败 Key 冷却时间
     *
     * @param keyCooldown 冷却时间
     */
    public void setKeyCooldown(Duration keyCooldown) {
        this.keyCooldown = keyCooldown == null ? Duration.ofMinutes(10) : keyCooldown;
    }

    /**
     * description : 返回系统提示词资源路径
     *
     * @return 资源路径
     */
    public String getSystemPromptPath() {
        return systemPromptPath;
    }

    /**
     * description : 设置系统提示词资源路径
     *
     * @param systemPromptPath 资源路径
     */
    public void setSystemPromptPath(String systemPromptPath) {
        this.systemPromptPath = systemPromptPath;
    }

    /**
     * description : 单个可选模型配置
     */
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

        /**
         * description : 返回模型编码
         *
         * @return 模型编码
         */
        public String getCode() {
            return code;
        }

        /**
         * description : 设置模型编码
         *
         * @param code 模型编码
         */
        public void setCode(String code) {
            this.code = code;
        }

        /**
         * description : 返回模型名称
         *
         * @return 模型名称
         */
        public String getName() {
            return name;
        }

        /**
         * description : 设置模型名称
         *
         * @param name 模型名称
         */
        public void setName(String name) {
            this.name = name;
        }

        /**
         * description : 返回是否启用
         *
         * @return 是否启用
         */
        public boolean isEnabled() {
            return enabled;
        }

        /**
         * description : 设置是否启用
         *
         * @param enabled 是否启用
         */
        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }
}
