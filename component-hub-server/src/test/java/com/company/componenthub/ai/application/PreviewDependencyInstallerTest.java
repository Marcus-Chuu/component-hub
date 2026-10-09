package com.company.componenthub.ai.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PreviewDependencyInstallerTest {
    /**
     * description : 构造配置
     *
     * @return 配置
     */
    private static PreviewBundleProperties properties() {
        PreviewBundleProperties properties = new PreviewBundleProperties();
        properties.setTrustedBuildEnvironment(true);
        properties.setInstallTimeout(Duration.ofSeconds(30));
        return properties;
    }

    /**
     * description : 写出仓库描述文件
     *
     * @param root 仓库目录
     * @param lockFile 锁文件名，可为 null
     * @throws IOException 写入失败
     */
    private static void prepareRepository(Path root, String lockFile) throws IOException {
        Files.writeString(root.resolve("package.json"), "{\"name\":\"demo\"}", StandardCharsets.UTF_8);
        if (lockFile != null) Files.writeString(root.resolve(lockFile), "lock", StandardCharsets.UTF_8);
    }

    @Test
    void picksInstallCommandByLockFile() throws IOException {
        var installer = new PreviewDependencyInstaller(properties(), (command, work, stdin, stdout, stderr, timeout) -> 0);

        Path npmCi = Files.createTempDirectory("installer-npm-ci");
        prepareRepository(npmCi, "package-lock.json");
        assertThat(installer.installCommand(npmCi)).containsExactly(
                System.getProperty("os.name", "").toLowerCase().contains("win") ? "npm.cmd" : "npm",
                "ci", "--ignore-scripts");

        Path npmInstall = Files.createTempDirectory("installer-npm-install");
        prepareRepository(npmInstall, null);
        assertThat(installer.installCommand(npmInstall)).contains("install", "--ignore-scripts");

        Path pnpm = Files.createTempDirectory("installer-pnpm");
        prepareRepository(pnpm, "pnpm-lock.yaml");
        assertThat(installer.installCommand(pnpm)).contains("--frozen-lockfile", "--ignore-scripts");
        assertThat(installer.installCommand(pnpm).getFirst()).contains("pnpm");

        Path yarn = Files.createTempDirectory("installer-yarn");
        prepareRepository(yarn, "yarn.lock");
        assertThat(installer.installCommand(yarn).getFirst()).contains("yarn");
        assertThat(installer.installCommand(yarn)).contains("--ignore-scripts");
    }

    @Test
    void honoursConfiguredInstallCommand(@TempDir Path root) {
        PreviewBundleProperties properties = properties();
        properties.setInstallCommand("npm install --registry http://npm.intranet/repository/npm/");
        var installer = new PreviewDependencyInstaller(properties, (command, work, stdin, stdout, stderr, timeout) -> 0);

        assertThat(installer.installCommand(root))
                .containsExactly("npm", "install", "--registry", "http://npm.intranet/repository/npm/", "--ignore-scripts");
    }

    @Test
    void installsOnceAndRecordsSignature(@TempDir Path root) throws IOException {
        prepareRepository(root, "package-lock.json");
        List<List<String>> invocations = new ArrayList<>();
        PreviewCommandRunner runner = (command, work, stdin, stdout, stderr, timeout) -> {
            invocations.add(command);
            Files.createDirectories(work.resolve("node_modules/.bin"));
            Files.writeString(work.resolve("node_modules/.bin/esbuild"), "stub", StandardCharsets.UTF_8);
            return 0;
        };
        var installer = new PreviewDependencyInstaller(properties(), runner);

        assertThat(installer.ensure(root)).isEmpty();
        assertThat(invocations).hasSize(1);

        // 依赖签名未变化时不会重复安装
        assertThat(installer.ensure(root)).isEmpty();
        assertThat(invocations).hasSize(1);

        // package.json 变化后需要重新安装
        Files.writeString(root.resolve("package.json"), "{\"name\":\"demo\",\"version\":\"2\"}", StandardCharsets.UTF_8);
        assertThat(installer.ensure(root)).isEmpty();
        assertThat(invocations).hasSize(2);
    }

    @Test
    void reportsFailureDetail(@TempDir Path root) throws IOException {
        prepareRepository(root, "package-lock.json");
        var installer = new PreviewDependencyInstaller(properties(), (command, work, stdin, stdout, stderr, timeout) -> {
            Files.writeString(stderr, "npm ERR! code EAI_AGAIN", StandardCharsets.UTF_8);
            return 1;
        });

        assertThat(installer.ensure(root))
                .hasSize(1)
                .allMatch(item -> item.contains("仓库依赖安装失败") && item.contains("EAI_AGAIN"));
    }

    @Test
    void reportsMissingPackageManager(@TempDir Path root) {
        var installer = new PreviewDependencyInstaller(properties(), (command, work, stdin, stdout, stderr, timeout) -> 0);

        assertThat(installer.ensure(root)).anyMatch(item -> item.contains("未找到 npm"));
    }

    @Test
    void skipsInstallWhenDisabled(@TempDir Path root) {
        PreviewBundleProperties properties = properties();
        properties.setInstallDependencies(false);
        var installer = new PreviewDependencyInstaller(properties, (command, work, stdin, stdout, stderr, timeout) -> 0);

        assertThat(installer.ensure(root)).anyMatch(item -> item.contains("已关闭自动安装"));
    }

    @Test
    void reusesExistingDependenciesWhenAutoInstallIsDisabled(@TempDir Path root) throws IOException {
        Files.createDirectories(root.resolve("node_modules"));
        PreviewBundleProperties properties = properties();
        properties.setInstallDependencies(false);
        var installer = new PreviewDependencyInstaller(properties,
                (command, work, stdin, stdout, stderr, timeout) -> { throw new AssertionError("不应执行安装命令"); });

        assertThat(installer.ensure(root)).isEmpty();
    }

    @Test
    void refusesInstallOutsideTrustedBuildEnvironment(@TempDir Path root) throws IOException {
        prepareRepository(root, "package-lock.json");
        PreviewBundleProperties properties = properties();
        properties.setTrustedBuildEnvironment(false);
        var installer = new PreviewDependencyInstaller(properties,
                (command, work, stdin, stdout, stderr, timeout) -> { throw new AssertionError("不应执行安装命令"); });

        assertThat(installer.ensure(root)).anyMatch(item -> item.contains("禁止自动执行"));
        assertThat(root.resolve("node_modules")).doesNotExist();
    }
}
