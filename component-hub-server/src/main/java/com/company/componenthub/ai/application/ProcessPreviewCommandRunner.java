package com.company.componenthub.ai.application;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * description : 基于 ProcessBuilder 的打包命令执行器。
 * 标准输入输出全部使用文件重定向而不是管道，避免受限运行环境禁止创建管道导致失败。
 */
@Component
public class ProcessPreviewCommandRunner implements PreviewCommandRunner {
    private final PreviewBundleProperties properties;

    public ProcessPreviewCommandRunner(PreviewBundleProperties properties) {
        this.properties = properties;
    }

    static void restrictEnvironment(Map<String, String> environment) {
        Set<String> allowed = Set.of("PATH", "SYSTEMROOT", "WINDIR", "COMSPEC", "PATHEXT",
                "TEMP", "TMP", "LANG", "LC_ALL");
        environment.keySet().removeIf(key -> !allowed.contains(key.toUpperCase(java.util.Locale.ROOT)));
        environment.put("npm_config_ignore_scripts", "true");
        environment.put("YARN_ENABLE_SCRIPTS", "false");
    }
    /**
     * description : 执行外部打包命令
     *
     * @param command 命令与参数
     * @param workDirectory 工作目录
     * @param stdinFile 标准输入内容文件
     * @param stdoutFile 标准输出落盘文件
     * @param stderrFile 标准错误落盘文件
     * @param timeout 超时时长
     * @return 退出码
     * @throws IOException 启动失败或超时
     * @throws InterruptedException 线程被中断
     */
    @Override
    public int run(List<String> command, Path workDirectory, Path stdinFile, Path stdoutFile, Path stderrFile,
                   Duration timeout) throws IOException, InterruptedException {
        return run(command, workDirectory, stdinFile, stdoutFile, stderrFile, timeout, null);
    }

    @Override
    public int run(List<String> command, Path workDirectory, Path stdinFile, Path stdoutFile, Path stderrFile,
                   Duration timeout, PreviewRuntimeContext runtime) throws IOException, InterruptedException {
        if (!properties.isTrustedBuildEnvironment()) {
            throw new IOException("未配置受信任的隔离构建环境");
        }
        ProcessBuilder builder = new ProcessBuilder(isolatedCommand(command, workDirectory, runtime));
        restrictEnvironment(builder.environment());
        configurePackageEnvironment(builder.environment());
        if (!properties.getSandboxWrapper().isBlank()) {
            Path ioDirectory = stdinFile.toAbsolutePath().normalize().getParent();
            if (!ioDirectory.equals(stdoutFile.toAbsolutePath().normalize().getParent())
                    || !ioDirectory.equals(stderrFile.toAbsolutePath().normalize().getParent()))
                throw new IOException("隔离预览的输入输出必须位于同一临时目录");
            builder.environment().put("COMPONENT_HUB_PREVIEW_IO", ioDirectory.toString());
        }
        if (runtime != null) runtime.configure(builder.environment());
        builder.directory(workDirectory.toFile());
        builder.redirectInput(ProcessBuilder.Redirect.from(stdinFile.toFile()));
        builder.redirectOutput(ProcessBuilder.Redirect.to(stdoutFile.toFile()));
        builder.redirectError(ProcessBuilder.Redirect.to(stderrFile.toFile()));
        Process process = builder.start();
        List<ProcessHandle> descendants = new ArrayList<>();
        try {
            long deadline = System.nanoTime() + timeout.toNanos();
            while (true) {
                process.descendants().forEach(child -> {
                    if (!descendants.contains(child)) descendants.add(child);
                });
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) throw new IOException("打包命令超时（" + timeout.toSeconds() + " 秒）");
                if (process.waitFor(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(50)), TimeUnit.NANOSECONDS)) {
                    return process.exitValue();
                }
            }
        } finally {
            // 中断、超时和正常退出都回收仍存活的后代；防止 npm 拉起的进程遗留。
            process.descendants().forEach(child -> {
                if (!descendants.contains(child)) descendants.add(child);
            });
            for (int index = descendants.size() - 1; index >= 0; index--) {
                if (descendants.get(index).isAlive()) descendants.get(index).destroyForcibly();
            }
            if (process.isAlive()) process.destroyForcibly();
            boolean interrupted = Thread.interrupted();
            try {
                process.waitFor(5, TimeUnit.SECONDS);
                for (ProcessHandle child : descendants) {
                    try { child.onExit().get(5, TimeUnit.SECONDS); }
                    catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ignored) { }
                }
            } catch (InterruptedException exception) {
                interrupted = true;
            } finally {
                if (interrupted) Thread.currentThread().interrupt();
            }
        }
    }
    List<String> isolatedCommand(List<String> command, Path workDirectory, PreviewRuntimeContext runtime) throws IOException {
        List<String> selected = runtime == null ? command : runtime.command(command);
        if (properties.getSandboxWrapper().isBlank()) return selected;
        Path wrapper = Path.of(properties.getSandboxWrapper());
        if (!wrapper.isAbsolute() || !java.nio.file.Files.isRegularFile(wrapper) || !java.nio.file.Files.isExecutable(wrapper))
            throw new IOException("预览沙箱包装器必须是管理员配置的绝对可执行文件路径");
        var wrapped = new ArrayList<String>();
        wrapped.add(wrapper.toString());
        wrapped.add(workDirectory.toAbsolutePath().normalize().toString());
        wrapped.addAll(selected);
        return List.copyOf(wrapped);
    }
    void configurePackageEnvironment(Map<String, String> environment) throws IOException {
        if (!properties.getRegistry().isBlank()) {
            java.net.URI uri;
            try { uri = java.net.URI.create(properties.getRegistry()); }
            catch (IllegalArgumentException exception) { throw new IOException("registry 必须是有效的 http(s) URL"); }
            if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
                throw new IOException("registry 必须是无认证参数的 http(s) URL；凭据请使用受控配置文件");
            }
            environment.put("npm_config_registry", properties.getRegistry());
            environment.put("npm_config_replace_registry_host", "always");
            environment.put("npm_config_audit", "false");
            environment.put("npm_config_fund", "false");
            environment.put("npm_config_update_notifier", "false");
            environment.put("YARN_NPM_REGISTRY_SERVER", properties.getRegistry());
        }
        if (!properties.getNpmUserconfig().isBlank()) {
            Path config = Path.of(properties.getNpmUserconfig()).toAbsolutePath().normalize();
            if (!java.nio.file.Files.isRegularFile(config)) throw new IOException("npm-userconfig 文件不存在");
            environment.put("npm_config_userconfig", config.toString());
        }
        if (!properties.getCacheDirectory().isBlank()) {
            Path cache = Path.of(properties.getCacheDirectory()).toAbsolutePath().normalize();
            java.nio.file.Files.createDirectories(cache);
            environment.put("npm_config_cache", cache.toString());
            environment.put("YARN_CACHE_FOLDER", cache.toString());
        }
        environment.put("YARN_NODE_LINKER", "node-modules");
        // CI would otherwise make even a no-lockfile Yarn install immutable. The planner adds --immutable only with a lock.
        environment.put("YARN_ENABLE_IMMUTABLE_INSTALLS", "false");
        if (!properties.isStrictLockfile()) {
            environment.put("npm_config_engine_strict", "false");
        }
        environment.put("CI", "true");
    }
}
