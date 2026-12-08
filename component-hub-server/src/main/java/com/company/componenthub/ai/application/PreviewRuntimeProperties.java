package com.company.componenthub.ai.application;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Operator-provisioned runtimes. Repository content and model output cannot register executables. */
@Component
@ConfigurationProperties(prefix = "component-hub.preview.runtime")
public class PreviewRuntimeProperties {
    private boolean enabled;
    private boolean aiRecovery = true;
    private int maxAdjustments = 2;
    private String model = "";
    private String defaultProfile = "";
    private String workDirectory = "data/preview-runtime";
    private java.time.Duration decisionTimeout = java.time.Duration.ofSeconds(30);
    private List<Profile> profiles = new ArrayList<>();

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean value) { enabled = value; }
    public boolean isAiRecovery() { return aiRecovery; }
    public void setAiRecovery(boolean value) { aiRecovery = value; }
    public int getMaxAdjustments() { return Math.max(0, Math.min(2, maxAdjustments)); }
    public void setMaxAdjustments(int value) { maxAdjustments = value; }
    public String getModel() { return model; }
    public void setModel(String value) { model = value == null ? "" : value.trim(); }
    public String getDefaultProfile() { return defaultProfile; }
    public void setDefaultProfile(String value) { defaultProfile = value == null ? "" : value.trim(); }
    public String getWorkDirectory() { return workDirectory; }
    public void setWorkDirectory(String value) { workDirectory = value; }
    public java.time.Duration getDecisionTimeout() {
        return decisionTimeout.compareTo(java.time.Duration.ofSeconds(60)) > 0 ? java.time.Duration.ofSeconds(60) : decisionTimeout;
    }
    public void setDecisionTimeout(java.time.Duration value) {
        decisionTimeout = value == null || value.isNegative() || value.isZero() ? java.time.Duration.ofSeconds(30) : value;
    }
    public List<Profile> getProfiles() { return profiles; }
    public void setProfiles(List<Profile> value) { profiles = value == null ? new ArrayList<>() : value; }

    public static class Profile {
        private String id = "";
        private String nodeExecutable = "";
        private Map<String, String> packageManagers = new LinkedHashMap<>();
        private List<String> aliases = new ArrayList<>();

        public String getId() { return id; }
        public void setId(String value) { id = value; }
        public String getNodeExecutable() { return nodeExecutable; }
        public void setNodeExecutable(String value) { nodeExecutable = value; }
        /** Values are absolute JS CLI entry files, executed using this profile's Node. */
        public Map<String, String> getPackageManagers() { return packageManagers; }
        public void setPackageManagers(Map<String, String> value) { packageManagers = value; }
        public List<String> getAliases() { return aliases; }
        public void setAliases(List<String> value) { aliases = value == null ? List.of() : value; }
    }
}
