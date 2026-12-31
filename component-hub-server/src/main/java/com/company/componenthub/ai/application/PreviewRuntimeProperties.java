package com.company.componenthub.ai.application;

import lombok.Getter;
import lombok.Setter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 由运维预配置的运行环境，仓库和模型均不能注册可执行程序。校验逻辑保留在显式访问器内。 */
@Component
@ConfigurationProperties(prefix = "component-hub.preview.runtime")
@Getter
@Setter
public class PreviewRuntimeProperties {
    private boolean enabled;
    private boolean aiRecovery = true;
    private int maxAdjustments = 2;
    private String model = "";
    private String defaultProfile = "";
    private String workDirectory = "data/preview-runtime";
    private java.time.Duration decisionTimeout = java.time.Duration.ofSeconds(30);
    private List<Profile> profiles = new ArrayList<>();

    /** 将自动调整次数限制为零至两次，避免异常配置触发无限重建。 */
    public int getMaxAdjustments() { return Math.max(0, Math.min(2, maxAdjustments)); }

    public void setModel(String value) { model = value == null ? "" : value.trim(); }

    public void setDefaultProfile(String value) { defaultProfile = value == null ? "" : value.trim(); }

    /** 模型环境决策最多等待一分钟，耗时构建另有独立时限。 */
    public java.time.Duration getDecisionTimeout() {
        return decisionTimeout.compareTo(java.time.Duration.ofSeconds(60)) > 0 ? java.time.Duration.ofSeconds(60) : decisionTimeout;
    }
    public void setDecisionTimeout(java.time.Duration value) {
        decisionTimeout = value == null || value.isNegative() || value.isZero() ? java.time.Duration.ofSeconds(30) : value;
    }

    public void setProfiles(List<Profile> value) { profiles = value == null ? new ArrayList<>() : value; }

    @Getter
    @Setter
    public static class Profile {
        private String id = "";
        private String nodeExecutable = "";
        private Map<String, String> packageManagers = new LinkedHashMap<>();
        private List<String> aliases = new ArrayList<>();

        public void setPackageManagers(Map<String, String> value) { packageManagers = value; }

        public void setAliases(List<String> value) { aliases = value == null ? List.of() : value; }
    }
}
