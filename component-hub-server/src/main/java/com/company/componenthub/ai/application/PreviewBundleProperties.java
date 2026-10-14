package com.company.componenthub.ai.application;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * description : 预览第三方依赖打包配置
 */
@Component
@ConfigurationProperties(prefix = "component-hub.preview.bundle")
public class PreviewBundleProperties {
    /**
     * 是否启用服务端依赖打包
     */
    private boolean enabled = true;

    /** 必须由运维确认运行在独立低权限构建环境；此开关本身不提供隔离。 */
    private boolean trustedBuildEnvironment = false;

    public boolean isTrustedBuildEnvironment() { return trustedBuildEnvironment; }

    public void setTrustedBuildEnvironment(boolean value) { trustedBuildEnvironment = value; }

    /**
     * 单个组件最多打包的第三方依赖个数
     */
    private int maxSpecifiers = 8;

    /**
     * 单个依赖打包产物最大字节数
     */
    private long maxSpecifierBytes = 700 * 1024;

    /**
     * 预览包总体最大字节数
     */
    private long maxTotalBytes = 4 * 1024 * 1024;

    /**
     * 单次打包命令超时
     */
    private Duration timeout = Duration.ofSeconds(60);

    /**
     * 打包器可执行文件路径，留空时自动在仓库依赖中探测
     */
    private String executable = "";

    /**
     * 追加给打包器的额外参数
     */
    private List<String> extraArgs = new ArrayList<>();

    /**
     * 缺少 node_modules 时是否自动安装仓库依赖
     */
    private boolean installDependencies = true;

    /**
     * 依赖安装命令，留空时按锁文件自动选择
     */
    private String installCommand = "";

    /** 内网源与包管理器选择解耦；不在这里配置认证信息。 */
    private String registry = "";
    private String npmUserconfig = "";
    private String cacheDirectory = "";
    private String logDirectory = "logs/preview-build";
    /** 默认严格遵守锁文件；关闭后允许在可丢弃工作区重新解析依赖。 */
    private boolean strictLockfile = true;
    /** Controlled style toolchain; empty means resolve compiler dependencies from the owning repository package. */
    private String styleToolDirectory = "";
    private String nodeExecutable = "node";
    /** Literal SCSS/Sass/Less prefixes, not executable repository build configuration. */
    private java.util.Map<String, String> styleAdditionalData = new java.util.LinkedHashMap<>();

    public String getStyleToolDirectory() { return styleToolDirectory; }
    public void setStyleToolDirectory(String value) { styleToolDirectory = value == null ? "" : value.trim(); }
    public String getNodeExecutable() { return nodeExecutable; }
    public void setNodeExecutable(String value) { nodeExecutable = value == null || value.isBlank() ? "node" : value.trim(); }
    public java.util.Map<String, String> getStyleAdditionalData() { return styleAdditionalData; }
    public void setStyleAdditionalData(java.util.Map<String, String> value) { styleAdditionalData = value == null ? java.util.Map.of() : java.util.Map.copyOf(value); }

    public String getRegistry() { return registry; }
    public void setRegistry(String value) { registry = value == null ? "" : value.trim(); }
    public String getNpmUserconfig() { return npmUserconfig; }
    public void setNpmUserconfig(String value) { npmUserconfig = value == null ? "" : value.trim(); }
    public String getCacheDirectory() { return cacheDirectory; }
    public void setCacheDirectory(String value) { cacheDirectory = value == null ? "" : value.trim(); }
    public String getLogDirectory() { return logDirectory; }
    public void setLogDirectory(String value) { logDirectory = value == null || value.isBlank() ? "logs/preview-build" : value.trim(); }
    public boolean isStrictLockfile() { return strictLockfile; }
    public void setStrictLockfile(boolean value) { strictLockfile = value; }

    /**
     * 依赖安装超时
     */
    private Duration installTimeout = Duration.ofMinutes(10);

    /**
     * description : 返回是否启用服务端依赖打包
     *
     * @return 是否启用
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * description : 设置是否启用服务端依赖打包
     *
     * @param enabled 是否启用
     */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * description : 返回最多打包的依赖个数
     *
     * @return 依赖个数
     */
    public int getMaxSpecifiers() {
        return maxSpecifiers;
    }

    /**
     * description : 设置最多打包的依赖个数
     *
     * @param maxSpecifiers 依赖个数
     */
    public void setMaxSpecifiers(int maxSpecifiers) {
        this.maxSpecifiers = Math.max(1, maxSpecifiers);
    }

    /**
     * description : 返回单个依赖打包产物大小上限
     *
     * @return 字节数
     */
    public long getMaxSpecifierBytes() {
        return maxSpecifierBytes;
    }

    /**
     * description : 设置单个依赖打包产物大小上限
     *
     * @param maxSpecifierBytes 字节数
     */
    public void setMaxSpecifierBytes(long maxSpecifierBytes) {
        this.maxSpecifierBytes = Math.max(64 * 1024, maxSpecifierBytes);
    }

    /**
     * description : 返回预览包总体大小上限
     *
     * @return 字节数
     */
    public long getMaxTotalBytes() {
        return maxTotalBytes;
    }

    /**
     * description : 设置预览包总体大小上限
     *
     * @param maxTotalBytes 字节数
     */
    public void setMaxTotalBytes(long maxTotalBytes) {
        this.maxTotalBytes = Math.max(1024 * 1024, maxTotalBytes);
    }

    /**
     * description : 返回打包命令超时
     *
     * @return 超时时长
     */
    public Duration getTimeout() {
        return timeout;
    }

    /**
     * description : 设置打包命令超时
     *
     * @param timeout 超时时长
     */
    public void setTimeout(Duration timeout) {
        this.timeout = timeout == null || timeout.isNegative() || timeout.isZero() ? Duration.ofSeconds(60) : timeout;
    }

    /**
     * description : 返回打包器可执行文件路径
     *
     * @return 可执行文件路径
     */
    public String getExecutable() {
        return executable;
    }

    /**
     * description : 设置打包器可执行文件路径
     *
     * @param executable 可执行文件路径
     */
    public void setExecutable(String executable) {
        this.executable = executable == null ? "" : executable.trim();
    }

    /**
     * description : 返回额外打包参数
     *
     * @return 参数列表
     */
    public List<String> getExtraArgs() {
        return extraArgs;
    }

    /**
     * description : 设置额外打包参数
     *
     * @param extraArgs 参数列表
     */
    public void setExtraArgs(List<String> extraArgs) {
        this.extraArgs = extraArgs == null ? new ArrayList<>() : new ArrayList<>(extraArgs);
    }

    /**
     * description : 返回是否自动安装仓库依赖
     *
     * @return 是否自动安装
     */
    public boolean isInstallDependencies() {
        return installDependencies;
    }

    /**
     * description : 设置是否自动安装仓库依赖
     *
     * @param installDependencies 是否自动安装
     */
    public void setInstallDependencies(boolean installDependencies) {
        this.installDependencies = installDependencies;
    }

    /**
     * description : 返回依赖安装命令
     *
     * @return 安装命令
     */
    public String getInstallCommand() {
        return installCommand;
    }

    /**
     * description : 设置依赖安装命令
     *
     * @param installCommand 安装命令
     */
    public void setInstallCommand(String installCommand) {
        this.installCommand = installCommand == null ? "" : installCommand.trim();
    }

    /**
     * description : 返回依赖安装超时
     *
     * @return 超时时长
     */
    public Duration getInstallTimeout() {
        return installTimeout;
    }

    /**
     * description : 设置依赖安装超时
     *
     * @param installTimeout 超时时长
     */
    public void setInstallTimeout(Duration installTimeout) {
        this.installTimeout = installTimeout == null || installTimeout.isNegative() || installTimeout.isZero()
                ? Duration.ofMinutes(10) : installTimeout;
    }
}
