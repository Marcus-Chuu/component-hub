package com.company.componenthub.ai.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * description : 组件仓库依赖安装器。
 * 仓库缓存目录只做代码检出，预览要在仓库内调用打包器就必须有 node_modules；
 * 这里按锁文件识别包管理器，在缺少依赖或依赖已过期时安装一次，并把结果记录在标记文件里。
 */
@Component
public class PreviewDependencyInstaller {
    /**
     * 日志
     */
    private static final Logger log = LoggerFactory.getLogger(PreviewDependencyInstaller.class);

    /**
     * 依赖已安装的标记文件
     */
    private static final String MARKER = ".component-hub-install";

    /**
     * 打包配置
     */
    private final PreviewBundleProperties properties;

    /**
     * 命令执行器
     */
    private final PreviewCommandRunner runner;

    /**
     * description : 创建依赖安装器
     *
     * @param properties 打包配置
     * @param runner 命令执行器
     */
    public PreviewDependencyInstaller(PreviewBundleProperties properties, PreviewCommandRunner runner) {
        this.properties = properties;
        this.runner = runner;
    }

    /**
     * description : 确保仓库依赖可用
     *
     * @param workTree 仓库工作目录
     * @return 提示信息列表，空列表表示依赖可用
     */
    public synchronized List<String> ensure(Path workTree) {
        if (!properties.isTrustedBuildEnvironment()) {
            return List.of("未配置受信任的隔离构建环境，禁止自动执行仓库安装命令。");
        }
        if (!properties.isInstallDependencies()) {
            if (Files.isDirectory(workTree.resolve("node_modules"))) return List.of();
            return List.of("仓库依赖未安装且已关闭自动安装，第三方依赖仍按空实现降级；"
                    + "可在仓库内手动执行依赖安装，或开启 component-hub.preview.bundle.install-dependencies。");
        }
        String signature = signature(workTree);
        Path marker = workTree.resolve("node_modules").resolve(MARKER);
        if (Files.isDirectory(workTree.resolve("node_modules")) && signature.equals(readQuietly(marker))) {
            return List.of();
        }
        return install(workTree, marker, signature);
    }

    /**
     * description : 执行依赖安装
     *
     * @param workTree 仓库工作目录
     * @param marker 标记文件
     * @param signature 依赖签名
     * @return 提示信息列表
     */
    private List<String> install(Path workTree, Path marker, String signature) {
        List<String> command = installCommand(workTree);
        if (command.isEmpty()) {
            return List.of("未找到 npm / pnpm / yarn 命令，无法安装仓库依赖，第三方依赖仍按空实现降级。");
        }
        Path workspace = null;
        try {
            workspace = Files.createTempDirectory("component-hub-install-");
            Path stdin = workspace.resolve("stdin.log");
            Path stdout = workspace.resolve("install.log");
            Path stderr = workspace.resolve("install.err");
            Files.writeString(stdin, "", StandardCharsets.UTF_8);
            // 失败或被中断后不得继续使用上一次的成功标记。
            Files.deleteIfExists(marker);
            log.info("开始安装组件仓库依赖：仓库={}，命令={}", workTree, String.join(" ", command));
            int exitCode = runner.run(command, workTree, stdin, stdout, stderr, properties.getInstallTimeout());
            if (exitCode != 0) {
                String detail = tail(readQuietly(stderr));
                log.warn("组件仓库依赖安装失败：仓库={}，退出码={}，错误={}", workTree, exitCode, detail);
                return List.of("仓库依赖安装失败（" + String.join(" ", command) + "）：" + detail
                        + "；第三方依赖仍按空实现降级。");
            }
            Files.createDirectories(marker.getParent());
            Files.writeString(marker, signature, StandardCharsets.UTF_8);
            log.info("组件仓库依赖安装完成：仓库={}", workTree);
            return List.of();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return List.of("仓库依赖安装被中断，第三方依赖仍按空实现降级。");
        } catch (IOException exception) {
            log.warn("组件仓库依赖安装异常：仓库={}，异常={}", workTree, exception.getMessage());
            return List.of("仓库依赖安装异常：" + exception.getMessage() + "；第三方依赖仍按空实现降级。");
        } finally {
            if (workspace != null) deleteQuietly(workspace);
        }
    }

    /**
     * description : 按锁文件选择安装命令
     *
     * @param workTree 仓库工作目录
     * @return 命令与参数，无法确定时返回空列表
     */
    List<String> installCommand(Path workTree) {
        if (!properties.getInstallCommand().isBlank()) {
            List<String> command = new ArrayList<>(splitCommand(properties.getInstallCommand()));
            command.add("--ignore-scripts");
            return command;
        }
        boolean windows = isWindows();
        if (Files.isRegularFile(workTree.resolve("pnpm-lock.yaml"))) {
            List<String> command = new ArrayList<>(List.of(windows ? "pnpm.cmd" : "pnpm", "install"));
            command.add("--frozen-lockfile");
            command.add("--ignore-scripts");
            return command;
        }
        if (Files.isRegularFile(workTree.resolve("yarn.lock"))) {
            List<String> command = new ArrayList<>(List.of(windows ? "yarn.cmd" : "yarn", "install"));
            command.add("--frozen-lockfile");
            command.add("--ignore-scripts");
            return command;
        }
        List<String> command = new ArrayList<>(List.of(windows ? "npm.cmd" : "npm"));
        command.add(Files.isRegularFile(workTree.resolve("package-lock.json")) ? "ci" : "install");
        command.add("--ignore-scripts");
        return Files.isRegularFile(workTree.resolve("package.json")) ? command : List.of();
    }

    /**
     * description : 计算 package.json 与锁文件的内容签名
     *
     * @param workTree 仓库工作目录
     * @return 签名
     */
    private String signature(Path workTree) {
        StringBuilder builder = new StringBuilder();
        for (String name : List.of("package.json", "package-lock.json", "pnpm-lock.yaml", "yarn.lock")) {
            Path file = workTree.resolve(name);
            builder.append(name).append(':');
            if (!Files.isRegularFile(file)) {
                builder.append("missing\n");
                continue;
            }
            try {
                builder.append(HexFormat.of().formatHex(sha256(Files.readAllBytes(file)))).append('\n');
            } catch (IOException exception) {
                builder.append("unreadable\n");
            }
        }
        return HexFormat.of().formatHex(sha256(builder.toString().getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * description : 计算 SHA-256 摘要
     *
     * @param content 内容
     * @return 摘要字节
     */
    private static byte[] sha256(byte[] content) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(content);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("当前环境不支持 SHA-256", exception);
        }
    }

    /**
     * description : 按空白拆分自定义命令
     *
     * @param command 命令原文
     * @return 命令与参数
     */
    private static List<String> splitCommand(String command) {
        List<String> parts = new ArrayList<>();
        for (String part : command.trim().split("\\s+")) {
            if (!part.isBlank()) parts.add(part);
        }
        return parts;
    }

    /**
     * description : 读取安装日志尾部
     *
     * @param content 日志内容
     * @return 尾部摘要
     */
    private static String tail(String content) {
        String trimmed = content == null ? "" : content.trim();
        return trimmed.length() > 400 ? "..." + trimmed.substring(trimmed.length() - 400) : trimmed;
    }

    /**
     * description : 读取文件内容，失败返回空串
     *
     * @param path 文件
     * @return 内容
     */
    private static String readQuietly(Path path) {
        try {
            return Files.isRegularFile(path) ? Files.readString(path, StandardCharsets.UTF_8).trim() : "";
        } catch (IOException exception) {
            return "";
        }
    }

    /**
     * description : 递归删除临时目录
     *
     * @param directory 目录
     */
    private static void deleteQuietly(Path directory) {
        try (var stream = Files.walk(directory)) {
            stream.sorted((left, right) -> right.getNameCount() - left.getNameCount()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 临时目录清理失败不影响预览结果
                }
            });
        } catch (IOException ignored) {
            // 临时目录清理失败不影响预览结果
        }
    }

    /**
     * description : 判断当前系统是否为 Windows
     *
     * @return 判断结果
     */
    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
