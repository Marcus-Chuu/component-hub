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
    @Test
    void realYarn1RejectsOutdatedFrozenLockButInstallsTheDependencyInRelaxedMode(@TempDir Path root) throws IOException {
        String shim = System.getProperty("os.name", "").toLowerCase().contains("win") ? "yarn.cmd" : "yarn";
        Path yarn = Path.of("..", "test-data", "tools", "preview-test-tools", "node_modules", ".bin", shim).toAbsolutePath().normalize();
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(yarn), "可选真实 Yarn 1.22.19 工具未安装");
        Files.writeString(root.resolve("package.json"), "{\"name\":\"legacy-lock-fixture\",\"version\":\"1.0.0\",\"packageManager\":\"yarn@1.22.19\",\"dependencies\":{\"local-fixture\":\"file:./fixture\"}}");
        Path dependency = Files.createDirectories(root.resolve("fixture"));
        Files.writeString(dependency.resolve("package.json"), "{\"name\":\"local-fixture\",\"version\":\"1.0.0\",\"main\":\"index.js\"}");
        Files.writeString(dependency.resolve("index.js"), "module.exports = 'preview-library-ready';");
        String lock = "# yarn lockfile v1\n";
        Files.writeString(root.resolve("yarn.lock"), lock);
        var properties = properties();
        properties.setInstallCommand("\"" + yarn + "\" install");
        properties.setRegistry("http://127.0.0.1:9/"); // A local-file dependency, no registry/network required.
        properties.setCacheDirectory(root.resolve("cache").toString());
        properties.setLogDirectory(root.resolve("diagnostics").toString());
        var installer = new PreviewDependencyInstaller(properties, new ProcessPreviewCommandRunner(properties));
        assertThat(installer.ensure(root)).singleElement().asString().contains("Your lockfile needs to be updated");
        properties.setStrictLockfile(false);
        assertThat(installer.ensure(root)).isEmpty();
        assertThat(root.resolve("node_modules/local-fixture/index.js")).exists();
        assertThat(Files.readString(root.resolve("yarn.lock"))).isEqualTo(lock);
        assertThat(installer.ensure(root)).isEmpty();
    }
    @Test
    void relaxedInstallRestoresModifiedLocksAndCanReuseItsCache(@TempDir Path root) throws IOException {
        prepareRepository(root, "yarn.lock");
        var properties = properties(); properties.setStrictLockfile(false);
        var calls = new ArrayList<List<String>>();
        var installer = new PreviewDependencyInstaller(properties, (command, work, stdin, stdout, stderr, timeout) -> {
            calls.add(command);
            Files.writeString(work.resolve("yarn.lock"), "resolved-preview-version");
            Files.createDirectories(work.resolve("node_modules"));
            return 0;
        });
        assertThat(installer.ensure(root)).isEmpty();
        assertThat(Files.readString(root.resolve("yarn.lock"))).isEqualTo("lock");
        assertThat(installer.ensure(root)).isEmpty();
        assertThat(calls).hasSize(1);
        assertThat(calls.getFirst()).contains("--pure-lockfile", "--ignore-scripts").doesNotContain("--frozen-lockfile");
    }

    @Test
    void relaxedFailedInstallStillRestoresSourceAndDoesNotMarkSuccess(@TempDir Path root) throws IOException {
        prepareRepository(root, "pnpm-lock.yaml");
        var properties = properties(); properties.setStrictLockfile(false);
        var installer = new PreviewDependencyInstaller(properties, (command, work, stdin, stdout, stderr, timeout) -> {
            Files.writeString(work.resolve("pnpm-lock.yaml"), "changed by failed install");
            Files.writeString(stderr, "error network unreachable");
            return 1;
        });
        assertThat(installer.ensure(root)).isNotEmpty();
        assertThat(Files.readString(root.resolve("pnpm-lock.yaml"))).isEqualTo("lock");
        assertThat(root.resolve("node_modules/.component-hub-install")).doesNotExist();
    }

    @Test
    void relaxedInstallDoesNotLeaveNewLockfilesOrAutopinManifestChanges(@TempDir Path root) throws IOException {
        prepareRepository(root, null);
        String original = Files.readString(root.resolve("package.json"));
        var properties = properties(); properties.setStrictLockfile(false);
        var installer = new PreviewDependencyInstaller(properties, (command, work, stdin, stdout, stderr, timeout) -> {
            Files.writeString(work.resolve("package-lock.json"), "generated");
            Files.writeString(work.resolve("package.json"), "{\"name\":\"demo\",\"packageManager\":\"npm@11\"}");
            Files.createDirectories(work.resolve("node_modules"));
            return 0;
        });
        assertThat(installer.ensure(root)).isEmpty();
        assertThat(root.resolve("package-lock.json")).doesNotExist();
        assertThat(Files.readString(root.resolve("package.json"))).isEqualTo(original);
    }
    /**
     * description : 构造配置
     *
     * @return 配置
     */
    private static PreviewBundleProperties properties() {
        PreviewBundleProperties properties = new PreviewBundleProperties();
        properties.setTrustedBuildEnvironment(true);
        properties.setInstallTimeout(Duration.ofSeconds(30));
        properties.setLogDirectory("target/preview-build-test");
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
                "ci", "--no-audit", "--no-fund", "--ignore-scripts");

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
    void honoursConfiguredInstallCommand(@TempDir Path root) throws IOException {
        PreviewBundleProperties properties = properties();
        properties.setInstallCommand("npm install --registry http://npm.intranet/repository/npm/");
        var installer = new PreviewDependencyInstaller(properties, (command, work, stdin, stdout, stderr, timeout) -> 0);

        assertThat(installer.installCommand(root))
                .containsExactly(
                        System.getProperty("os.name", "").toLowerCase().contains("win") ? "npm.cmd" : "npm",
                        "install", "--registry", "http://npm.intranet/repository/npm/", "--ignore-scripts");
    }

    @Test
    void resolvesWindowsShimForConfiguredInstallCommand(@TempDir Path root) throws IOException {
        // 自定义命令首段在 Windows 上必须补成 .cmd，否则 ProcessBuilder 直接 CreateProcess error=2
        String original = System.getProperty("os.name");
        try {
            System.setProperty("os.name", "Windows Server 2019");
            PreviewBundleProperties properties = properties();
            properties.setInstallCommand("npm ci --registry=http://npm.internal/repository/npm-group/ --no-audit --no-fund");
            var installer = new PreviewDependencyInstaller(properties, (command, work, stdin, stdout, stderr, timeout) -> 0);
            assertThat(installer.installCommand(root)).containsExactly(
                    "npm.cmd", "install", "--registry=http://npm.internal/repository/npm-group/",
                    "--no-audit", "--no-fund", "--ignore-scripts");

            // 显式给了路径或已带后缀时不能乱补
            properties.setInstallCommand("/opt/node/bin/npm ci");
            assertThat(installer.installCommand(root).getFirst()).isEqualTo("/opt/node/bin/npm.cmd");
            properties.setInstallCommand("pnpm.cmd install");
            assertThat(installer.installCommand(root).getFirst()).isEqualTo("pnpm.cmd");
        } finally {
            if (original == null) System.clearProperty("os.name");
            else System.setProperty("os.name", original);
        }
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

        assertThat(installer.ensure(root)).anyMatch(item -> item.contains("没有 package.json"));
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

    @Test
    void cachesPostInstallStateWhenNpmCreatesLockfile(@TempDir Path root) throws IOException {
        prepareRepository(root, null);
        List<List<String>> calls = new ArrayList<>();
        var installer = new PreviewDependencyInstaller(properties(), (command, work, stdin, stdout, stderr, timeout) -> {
            calls.add(command);
            Files.writeString(root.resolve("package-lock.json"), "created by npm");
            return 0;
        });
        assertThat(installer.ensure(root)).isEmpty();
        assertThat(installer.ensure(root)).isEmpty();
        assertThat(calls).hasSize(1);
        assertThat(calls.getFirst()).contains("install").doesNotContain("ci");
    }

    @Test
    void invalidatesCacheForWorkspaceManifestRegistryAndNpmConfig(@TempDir Path root) throws IOException {
        prepareRepository(root, "package-lock.json");
        Files.createDirectories(root.resolve("packages/ui"));
        Files.writeString(root.resolve("packages/ui/package.json"), "{}");
        Path config = root.resolve("controlled.npmrc"); Files.writeString(config, "registry=http://npm.local/\n");
        var properties = properties(); properties.setNpmUserconfig(config.toString());
        List<List<String>> calls = new ArrayList<>();
        var installer = new PreviewDependencyInstaller(properties, (command, work, stdin, stdout, stderr, timeout) -> { calls.add(command); return 0; });
        assertThat(installer.ensure(root)).isEmpty();
        assertThat(installer.ensure(root)).isEmpty(); assertThat(calls).hasSize(1);
        Files.writeString(root.resolve("packages/ui/package.json"), "{\"version\":\"2\"}");
        assertThat(installer.ensure(root)).isEmpty(); assertThat(calls).hasSize(2);
        properties.setRegistry("http://other.local/");
        assertThat(installer.ensure(root)).isEmpty(); assertThat(calls).hasSize(3);
        Files.writeString(config, "registry=http://npm.local/\nlegacy-peer-deps=true\n");
        assertThat(installer.ensure(root)).isEmpty(); assertThat(calls).hasSize(4);
    }

    @Test
    void retainsFirstErrorAndLogsBothStreamsWithoutRetryingLockFailure(@TempDir Path root) throws IOException {
        prepareRepository(root, "package-lock.json");
        var properties = properties(); properties.setLogDirectory(root.resolve("diagnostics").toString());
        List<List<String>> calls = new ArrayList<>();
        var installer = new PreviewDependencyInstaller(properties, (command, work, stdin, stdout, stderr, timeout) -> {
            calls.add(command);
            Files.writeString(stderr, "npm error code EUSAGE\nnpm error Missing: demo@2 from lock file\n" + "npm error help ci\n".repeat(150));
            Files.writeString(stdout, "install progress\n");
            return 1;
        });
        assertThat(installer.ensure(root)).singleElement().asString().contains("EUSAGE", "Missing: demo@2", "安装日志：", "不会自动删除锁文件");
        assertThat(calls).hasSize(1);
        assertThat(root.resolve("node_modules/.component-hub-install")).doesNotExist();
        try (var files = Files.walk(root.resolve("diagnostics"))) {
            Path log = files.filter(Files::isRegularFile).findFirst().orElseThrow();
            assertThat(Files.readString(log)).contains("install progress", "Missing: demo@2");
        }
        assertThat(installer.ensure(root)).isNotEmpty(); assertThat(calls).hasSize(2);
    }

    @Test
    void interruptionDoesNotMarkSuccessAndPreservesLog(@TempDir Path root) throws IOException {
        prepareRepository(root, null);
        var properties = properties(); properties.setLogDirectory(root.resolve("diagnostics").toString());
        var installer = new PreviewDependencyInstaller(properties, (command, work, stdin, stdout, stderr, timeout) -> {
            Files.writeString(stdout, "before interruption"); throw new InterruptedException();
        });
        try {
            assertThat(installer.ensure(root)).singleElement().asString().contains("被中断", "安装日志");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            assertThat(root.resolve("node_modules/.component-hub-install")).doesNotExist();
        } finally { Thread.interrupted(); }
    }

    @Test
    void performsRealNpmInstallWithoutLockAndSuppressesLifecycleScripts(@TempDir Path root) throws IOException {
        Files.writeString(root.resolve("package.json"), """
                {"name":"preview-install-fixture","version":"1.0.0","scripts":{
                  "postinstall":"node -e \\\"require('fs').writeFileSync('lifecycle-ran','bad')\\\""
                }}
                """);
        var properties = properties();
        properties.setInstallCommand("npm ci --no-audit --no-fund");
        properties.setRegistry("http://127.0.0.1:9/"); // dependency-free fixture, no network needed
        properties.setCacheDirectory(root.resolve("cache").toString());
        properties.setLogDirectory(root.resolve("diagnostics").toString());
        Files.writeString(root.resolve("controlled.npmrc"), "");
        properties.setNpmUserconfig(root.resolve("controlled.npmrc").toString());
        var installer = new PreviewDependencyInstaller(properties, new ProcessPreviewCommandRunner(properties));
        assertThat(installer.ensure(root)).isEmpty();
        assertThat(root.resolve("package-lock.json")).exists();
        assertThat(root.resolve("lifecycle-ran")).doesNotExist();
        assertThat(installer.ensure(root)).isEmpty();
    }

    @Test
    void retriesProductionOnlyInRelaxedModeWhenDevDependencyTriggersEngineError(@TempDir Path root) throws IOException {
        prepareRepository(root, "yarn.lock");
        var properties = properties();
        properties.setStrictLockfile(false);
        properties.setLogDirectory(root.resolve("diagnostics").toString());
        var calls = new ArrayList<List<String>>();
        var installer = new PreviewDependencyInstaller(properties, (command, work, stdin, stdout, stderr, timeout) -> {
            calls.add(command);
            if (calls.size() == 1) {
                Files.writeString(stderr, "error @achrinza/node-ipc@9.2.6: The engine \"node\" is incompatible with this module.");
                return 1;
            }
            Files.createDirectories(work.resolve("node_modules"));
            return 0;
        });

        assertThat(installer.ensure(root)).isEmpty();
        assertThat(calls).hasSize(2);
        assertThat(calls.get(0)).contains("--pure-lockfile", "--ignore-engines", "--ignore-scripts");
        assertThat(calls.get(1)).contains("--production");
        assertThat(root.resolve("node_modules/.component-hub-install")).exists();
    }
}
