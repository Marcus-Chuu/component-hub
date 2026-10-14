package com.company.componenthub.ai.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/** Install a package/workspace once per dependency/configuration signature. */
@Component
public class PreviewDependencyInstaller {
    private static final Logger log = LoggerFactory.getLogger(PreviewDependencyInstaller.class);
    private static final String MARKER = ".component-hub-install";
    private static final Set<String> INPUTS = Set.of("package.json", "package-lock.json", "npm-shrinkwrap.json",
            "pnpm-lock.yaml", "yarn.lock", "pnpm-workspace.yaml", ".npmrc", ".yarnrc.yml", ".yarnrc");
    private final PreviewBundleProperties properties;
    private final PreviewCommandRunner runner;
    public PreviewDependencyInstaller(PreviewBundleProperties properties, PreviewCommandRunner runner) {
        this.properties = properties;
        this.runner = runner;
    }
    public synchronized List<String> ensure(Path workTree) {
        if (!properties.isTrustedBuildEnvironment()) return List.of("未配置受信任的隔离构建环境，禁止自动执行仓库安装命令。");
        if (!properties.isInstallDependencies()) {
            if (Files.isDirectory(workTree.resolve("node_modules"))) return List.of();
            return List.of("仓库依赖未安装且已关闭自动安装；请在对应 package/workspace 安装依赖，或开启 install-dependencies。");
        }
        try {
            List<String> command = installCommand(workTree);
            Path marker = workTree.resolve("node_modules").resolve(MARKER);
            String signature = signature(workTree, command);
            if (Files.isDirectory(marker.getParent()) && !marker.getParent().toRealPath().startsWith(workTree.toRealPath())) {
                return List.of("node_modules 链接指向仓库外部，禁止修改共享依赖目录。");
            }
            if (Files.isDirectory(marker.getParent()) && signature.equals(readMarker(marker))) return List.of();
            Files.deleteIfExists(marker);
            return install(workTree, marker, command);
        } catch (IOException | IllegalArgumentException exception) {
            return List.of("仓库依赖安装配置错误：" + PreviewBuildDiagnostics.redact(exception.getMessage()));
        }
    }
    private List<String> install(Path workTree, Path marker, List<String> command) {
        Path workspace = null;
        String status = "启动失败";
        List<String> result = List.of();
        boolean preserveWorkspace = false;
        try {
            workspace = Files.createTempDirectory("component-hub-install-");
            Path stdin = workspace.resolve("stdin.log");
            Path stdout = workspace.resolve("install.log");
            Path stderr = workspace.resolve("install.err");
            Files.writeString(stdin, "");
            log.info("开始安装组件仓库依赖：仓库={}，命令={}", workTree, PreviewBuildDiagnostics.redact(String.join(" ", command)));
            PreviewInstallInputsSnapshot snapshot = properties.isStrictLockfile() ? null : PreviewInstallInputsSnapshot.capture(workTree, workspace);
            int exit;
            try {
                exit = runner.run(command, workTree, stdin, stdout, stderr, properties.getInstallTimeout());
            } finally {
                if (snapshot != null) {
                    try { snapshot.restore(workTree); }
                    catch (IOException exception) { preserveWorkspace = true; throw new IOException("无法恢复预览安装输入，保留诊断目录：" + workspace + "；" + exception.getMessage(), exception); }
                }
            }
            status = "exit=" + exit;
            String output = PreviewBuildDiagnostics.read(stderr) + "\n" + PreviewBuildDiagnostics.read(stdout);
            if (exit != 0) {
                String detail = PreviewBuildDiagnostics.installationSummary(output);
                String hint = PreviewBuildDiagnostics.hint(output);
                log.warn("组件仓库依赖安装失败：仓库={}，退出码={}，错误={}，建议={}", workTree, exit, detail, hint);
                result = List.of("仓库依赖安装失败：" + detail + "；" + hint + "；第三方依赖仍按空实现降级。");
            } else {
                Files.createDirectories(marker.getParent());
                // Cache post-install state: npm install can create/update the lockfile.
                Files.writeString(marker, signature(workTree, installCommand(workTree)), StandardCharsets.UTF_8);
                log.info("组件仓库依赖安装完成：仓库={}", workTree);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            status = "安装被中断";
            result = List.of("仓库依赖安装被中断，第三方依赖仍按空实现降级。");
        } catch (IOException | RuntimeException exception) {
            status = PreviewBuildDiagnostics.redact(exception.getMessage());
            String hint = status.contains("Cannot run program") ? "；请在隔离构建环境安装仓库要求的包管理器，并配置服务账号 PATH（Windows 使用 .cmd）" : "";
            result = List.of("仓库依赖安装异常：" + status + hint + "；第三方依赖仍按空实现降级。");
            log.warn("组件仓库依赖安装异常：仓库={}，异常={}", workTree, status);
        } finally {
            if (workspace != null) {
                try {
                    Path file = PreviewBuildDiagnostics.persist(properties, workTree, "install", command, status,
                            PreviewBuildDiagnostics.read(workspace.resolve("install.log")), PreviewBuildDiagnostics.read(workspace.resolve("install.err")));
                    log.info("组件仓库安装日志：{}", file);
                    if (!result.isEmpty()) result = List.of(result.getFirst() + "；安装日志：" + file);
                    if (!preserveWorkspace) deleteQuietly(workspace);
                } catch (IOException exception) {
                    log.warn("安装日志归档失败，保留临时诊断目录：{}", workspace);
                    if (!result.isEmpty()) result = List.of(result.getFirst() + "；日志归档失败，临时诊断目录：" + workspace);
                }
            }
        }
        return result;
    }
    List<String> installCommand(Path workTree) throws IOException { return PreviewInstallPlan.create(workTree, properties).command(); }
    private String signature(Path root, List<String> command) throws IOException {
        List<Path> files = new ArrayList<>();
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            int visited;
            @Override public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attrs) throws IOException {
                if (++visited > 20000) throw new IOException("仓库过大，依赖签名扫描超过 20000 个目录");
                return !directory.equals(root) && Set.of("node_modules", ".git", ".yarn", "dist", "build", ".next", "coverage").contains(directory.getFileName().toString())
                        ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (++visited > 100000) throw new IOException("仓库过大，依赖签名扫描超过 100000 个文件");
                if (INPUTS.contains(file.getFileName().toString())) {
                    if (!file.toRealPath().startsWith(root.toRealPath())) throw new IOException("依赖配置链接超出安装目录");
                    if (Files.size(file) > 16 * 1024 * 1024) throw new IOException("依赖配置超过 16MB：" + file.getFileName());
                    files.add(file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        files.sort(Path::compareTo);
        StringBuilder input = new StringBuilder("preview-install-v2\n" + command + "\n" + properties.isStrictLockfile()
                + "\n" + properties.getRegistry() + "\n" + properties.getCacheDirectory() + "\n" + properties.getNpmUserconfig());
        if (!properties.getNpmUserconfig().isBlank()) input.append('\n').append(hash(Files.readAllBytes(Path.of(properties.getNpmUserconfig()))));
        for (Path file : files) input.append('\n').append(root.relativize(file)).append(':').append(hash(Files.readAllBytes(file)));
        return hash(input.toString().getBytes(StandardCharsets.UTF_8));
    }
    private static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }
    private static String readMarker(Path marker) {
        try { return Files.isRegularFile(marker) ? Files.readString(marker).strip() : ""; }
        catch (IOException exception) { return ""; }
    }
    static void deleteQuietly(Path directory) {
        try (var stream = Files.walk(directory)) {
            stream.sorted((left, right) -> right.getNameCount() - left.getNameCount()).forEach(path -> {
                try { Files.deleteIfExists(path); } catch (IOException ignored) { }
            });
        } catch (IOException ignored) { }
    }
}
