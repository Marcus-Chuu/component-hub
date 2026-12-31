package com.company.componenthub.ai.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class PreviewInstallPlanTest {
    @TempDir Path root;
    private PreviewBundleProperties properties() { return new PreviewBundleProperties(); }
    private void manifest(String manager) throws Exception {
        Files.writeString(root.resolve("package.json"), "{\"name\":\"fixture\",\"packageManager\":\"" + manager + "\"}");
    }
    @ParameterizedTest
    @CsvSource({"npm@10.9.0,package-lock.json,npm,ci,--ignore-scripts", "npm@10.9.0,npm-shrinkwrap.json,npm,ci,--ignore-scripts",
            "pnpm@9.0.0,pnpm-lock.yaml,pnpm,install,--frozen-lockfile", "yarn@1.22.22,yarn.lock,yarn,install,--frozen-lockfile",
            "yarn@4.5.0,yarn.lock,yarn,install,--immutable"})
    void selectsDeclaredManagerAndCorrectLockMode(String declaration, String lock, String manager, String verb, String flag) throws Exception {
        manifest(declaration);
        Files.writeString(root.resolve(lock), "fixture");
        var plan = PreviewInstallPlan.create(root, properties());
        assertThat(plan.manager()).isEqualTo(manager);
        assertThat(plan.command()).contains(verb, flag);
        if (declaration.startsWith("yarn@4")) assertThat(plan.command()).doesNotContain("--ignore-scripts", "--frozen-lockfile");
    }
    @ParameterizedTest @CsvSource({"npm@10.0.0,npm", "pnpm@9.0.0,pnpm", "yarn@1.22.0,yarn", "yarn@4.0.0,yarn"})
    void installsWithoutLockfile(String declaration, String manager) throws Exception {
        manifest(declaration);
        var plan = PreviewInstallPlan.create(root, properties());
        assertThat(plan.manager()).isEqualTo(manager);
        assertThat(plan.command()).contains("install").doesNotContain("ci", "--immutable", "--frozen-lockfile");
    }
    @Test void infersModernYarnFromLockMetadata() throws Exception {
        manifest("");
        Files.writeString(root.resolve("yarn.lock"), "# yarn\n__metadata:\n  version: 8\n");
        assertThat(PreviewInstallPlan.create(root, properties()).command()).contains("--immutable").doesNotContain("--ignore-scripts");
    }
    @Test void rejectsAmbiguousLockfilesUntilManagerIsDeclared() throws Exception {
        manifest("");
        Files.writeString(root.resolve("yarn.lock"), "lock");
        Files.writeString(root.resolve("package-lock.json"), "lock");
        assertThatThrownBy(() -> PreviewInstallPlan.create(root, properties())).hasMessageContaining("多种锁文件");
        manifest("npm@10.0.0");
        assertThat(PreviewInstallPlan.create(root, properties()).manager()).isEqualTo("npm");
    }
    @Test void relaxedModeHonorsDeclaredManagerOverStaleForeignLock() throws Exception {
        manifest("npm@10.9.0");
        Files.writeString(root.resolve("yarn.lock"), "# yarn lockfile v1");
        var config = properties();
        assertThatThrownBy(() -> PreviewInstallPlan.create(root, config)).hasMessageContaining("锁文件");
        config.setStrictLockfile(false);
        assertThat(PreviewInstallPlan.create(root, config).manager()).isEqualTo("npm");
    }

    @Test void relaxedDualLocksChooseNpmAndHonorExplicitYarn() throws Exception {
        manifest("");
        Files.writeString(root.resolve("yarn.lock"), "# yarn lockfile v1");
        Files.writeString(root.resolve("package-lock.json"), "{}");
        var config = properties();
        config.setStrictLockfile(false);
        var plan = PreviewInstallPlan.create(root, config);
        assertThat(plan.manager()).isEqualTo("npm");
        assertThat(plan.command()).contains("install", "--package-lock=false", "--ignore-scripts").doesNotContain("ci");
        config.setInstallCommand("yarn install");
        assertThat(PreviewInstallPlan.create(root, config).command()).contains("--pure-lockfile");
        config.setInstallCommand("");
        manifest("yarn@1.22.22");
        assertThat(PreviewInstallPlan.create(root, config).manager()).isEqualTo("yarn");
    }

    @Test void relaxedDualLocksHonorWorkspaceAndManagerHints() throws Exception {
        var config = properties();
        config.setStrictLockfile(false);
        Files.writeString(root.resolve("package.json"), "{\"engines\":{\"yarn\":\"1.x\"}}");
        Files.writeString(root.resolve("yarn.lock"), "# yarn lockfile v1");
        Files.writeString(root.resolve("package-lock.json"), "{}");
        assertThat(PreviewInstallPlan.create(root, config).manager()).isEqualTo("yarn");
        manifest("");
        Files.writeString(root.resolve("yarn.lock"), "__metadata:\n  version: 8\n");
        assertThat(PreviewInstallPlan.create(root, config).manager()).isEqualTo("yarn");
        Files.writeString(root.resolve("pnpm-lock.yaml"), "lockfileVersion: 9");
        Files.writeString(root.resolve("pnpm-workspace.yaml"), "packages: []");
        assertThat(PreviewInstallPlan.create(root, config).manager()).isEqualTo("pnpm");
    }

    @Test void rejectsDeclaredManagerWithAnotherManagersLock() throws Exception {
        manifest("pnpm@9.0.0"); Files.writeString(root.resolve("package-lock.json"), "lock");
        assertThatThrownBy(() -> PreviewInstallPlan.create(root, properties())).hasMessageContaining("锁文件属于");
    }
    @Test void rejectsUnsupportedManagerAndMalformedManifest() throws Exception {
        manifest("bun@1.0.0");
        assertThatThrownBy(() -> PreviewInstallPlan.create(root, properties())).hasMessageContaining("暂不支持");
        Files.writeString(root.resolve("package.json"), "broken");
        assertThatThrownBy(() -> PreviewInstallPlan.create(root, properties())).hasMessageContaining("无法解析");
    }
    @Test void fixesLegacyFixedCiCommandOnlyWhenNpmLockIsAbsent() throws Exception {
        manifest("");
        var config = properties(); config.setInstallCommand("npm ci --registry=http://npm.local/ --no-audit");
        assertThat(PreviewInstallPlan.create(root, config).command()).contains("install", "--registry=http://npm.local/").doesNotContain("ci");
        Files.writeString(root.resolve("npm-shrinkwrap.json"), "lock");
        assertThat(PreviewInstallPlan.create(root, config).command()).contains("ci");
    }
    @Test void rejectsCustomNpmForPnpmRepository() throws Exception {
        manifest("pnpm@9.0.0"); var config = properties(); config.setInstallCommand("npm ci");
        assertThatThrownBy(() -> PreviewInstallPlan.create(root, config)).hasMessageContaining("改用 registry");
    }
    @Test void acceptsQuotedPathsAndRegistryWithoutShellParsing() throws Exception {
        manifest(""); var config = properties();
        config.setInstallCommand("\"C:\\Program Files\\nodejs\\npm.cmd\" install --userconfig \"C:\\Build Config\\.npmrc\"");
        assertThat(PreviewInstallPlan.create(root, config).command()).contains("C:\\Program Files\\nodejs\\npm.cmd", "C:\\Build Config\\.npmrc");
        assertThat(PreviewInstallPlan.splitCommand("npm install --registry='http://npm.local/'")).contains("--registry=http://npm.local/");
        assertThatThrownBy(() -> PreviewInstallPlan.splitCommand("npm install 'broken")).hasMessageContaining("引号未闭合");
    }
    @Test void rejectsShellAndScriptEnableFlags() throws Exception {
        manifest(""); var config = properties();
        for (String command : List.of("cmd /c npm install", "npx npm install", "npm install --ignore-scripts=false", "npm install --force")) {
            config.setInstallCommand(command);
            assertThatThrownBy(() -> PreviewInstallPlan.create(root, config)).isInstanceOf(java.io.IOException.class);
        }
    }
    @ParameterizedTest @CsvSource({"npm@10.0.0,package-lock.json", "pnpm@9.0.0,pnpm-lock.yaml", "yarn@1.22.19,yarn.lock", "yarn@4.0.0,yarn.lock"})
    void relaxedLockModeRequiresExplicitConfiguration(String manager, String lock) throws Exception {
        manifest(manager); Files.writeString(root.resolve(lock), "lock");
        var config = properties(); config.setStrictLockfile(false);
        assertThat(PreviewInstallPlan.create(root, config).command()).contains("install").doesNotContain("ci", "--immutable", "--frozen-lockfile");
    }
    @Test void yarn1CompatibilityModeDoesNotFreezeOrWriteTheSourceLockfile() throws Exception {
        manifest("yarn@1.22.19"); Files.writeString(root.resolve("yarn.lock"), "outdated");
        var config = properties(); config.setStrictLockfile(false);
        config.setInstallCommand("yarn install --frozen-lockfile=true");
        assertThat(PreviewInstallPlan.create(root, config).command()).contains("install", "--pure-lockfile", "--ignore-engines", "--ignore-scripts")
                .doesNotContain("--frozen-lockfile", "--frozen-lockfile=true", "--immutable");
        manifest("yarn@4.0.0"); config.setInstallCommand("yarn install --immutable=true");
        assertThat(PreviewInstallPlan.create(root, config).command()).contains("install")
                .doesNotContain("--pure-lockfile", "--immutable", "--immutable=true", "--ignore-scripts");
    }
    @Test void acceptsPnpmWorkspaceWithoutRootManifest() throws Exception {
        Files.writeString(root.resolve("pnpm-workspace.yaml"), "packages:\n  - 'apps/*'\n");
        assertThat(PreviewInstallPlan.create(root, properties()).command()).contains("install", "--no-frozen-lockfile");
        assertThat(PreviewInstallPlan.create(root, properties()).manager()).isEqualTo("pnpm");
    }
    @Test void supportsDevEnginesPackageManagerVersion() throws Exception {
        Files.writeString(root.resolve("package.json"), "{\"devEngines\":{\"packageManager\":{\"name\":\"yarn\",\"version\":\"^4.0.0\"}}}");
        assertThat(PreviewInstallPlan.create(root, properties()).command()).doesNotContain("--ignore-scripts", "--immutable");
    }
    @Test void normalizesLegacyYarnCommandForModernYarn() throws Exception {
        manifest("yarn@4.0.0"); Files.writeString(root.resolve("yarn.lock"), "lock");
        var config = properties(); config.setInstallCommand("yarn install --frozen-lockfile --ignore-scripts");
        assertThat(PreviewInstallPlan.create(root, config).command()).contains("--immutable").doesNotContain("--ignore-scripts", "--frozen-lockfile");
    }
    @Test void usesCiForConfiguredNpmInstallWhenStrictLockExists() throws Exception {
        manifest("npm@10.0.0"); Files.writeString(root.resolve("package-lock.json"), "lock");
        var config = properties(); config.setInstallCommand("npm install --legacy-peer-deps");
        assertThat(PreviewInstallPlan.create(root, config).command()).contains("ci", "--legacy-peer-deps").doesNotContain("install");
    }
    @Test void preservesPosixExecutableOnLinuxAndAddsCmdOnWindows() {
        String original = System.getProperty("os.name");
        try {
            System.setProperty("os.name", "Linux");
            assertThat(PreviewInstallPlan.platformExecutable("/opt/node/bin/npm")).isEqualTo("/opt/node/bin/npm");
            System.setProperty("os.name", "Windows 11");
            assertThat(PreviewInstallPlan.platformExecutable("C:\\Program Files\\nodejs\\npm")).isEqualTo("C:\\Program Files\\nodejs\\npm.cmd");
        } finally { if (original == null) System.clearProperty("os.name"); else System.setProperty("os.name", original); }
    }

    @Test void forwardsConfiguredRegistryToClassicYarnButNotBerry() throws Exception {
        var config = properties(); config.setRegistry("https://npm.internal/group/"); config.setStrictLockfile(false);
        manifest("yarn@1.22.19");
        assertThat(PreviewInstallPlan.create(root, config).command()).containsSequence("--registry", "https://npm.internal/group/");
        manifest("yarn@4.0.0");
        assertThat(PreviewInstallPlan.create(root, config).command()).doesNotContain("--registry");
    }

    @Test void retriesTarball404OnlyWithAnExplicitRegistryInRelaxedClassicYarn() {
        String failure = "error \"https://old.invalid/babel-runtime/-/babel-runtime-6.26.0.tgz\": Request failed \"404 Not Found\"";
        List<String> command = List.of("yarn", "install", "--pure-lockfile", "--ignore-scripts", "--registry", "https://npm.internal/group/");
        assertThat(PreviewInstallPlan.retryWithoutClassicYarnLock(command, false, failure)).contains("--no-lockfile", "--ignore-scripts")
                .containsSequence("--registry", "https://npm.internal/group/").doesNotContain("--pure-lockfile");
        assertThat(PreviewInstallPlan.retryWithoutClassicYarnLock(command, true, failure)).isEmpty();
        assertThat(PreviewInstallPlan.retryWithoutClassicYarnLock(command, false, "error 401 Unauthorized")).isEmpty();
        assertThat(PreviewInstallPlan.retryWithoutClassicYarnLock(command, false, "error 404 package metadata missing")).isEmpty();
        assertThat(PreviewInstallPlan.retryWithoutClassicYarnLock(List.of("yarn", "install", "--pure-lockfile"), false, failure)).isEmpty();
        assertThat(PreviewInstallPlan.retryWithoutClassicYarnLock(List.of("yarn", "install", "--pure-lockfile", "--registry"), false, failure)).isEmpty();
        assertThat(PreviewInstallPlan.retryWithoutClassicYarnLock(List.of("npm", "install", "--registry=https://npm.internal/"), false, failure)).isEmpty();
        assertThat(PreviewInstallPlan.retryWithoutClassicYarnLock(List.of("yarn", "install", "--registry=https://npm.internal/"), false, failure)).isEmpty();
    }

    @Test void retriesProductionOnlyForSingleRuntimeEngineMismatchWhenRelaxed() {
        String engineError = "error @achrinza/node-ipc@9.2.6: The engine \"node\" is incompatible with this module.";
        List<String> yarnCommand = List.of("yarn", "install", "--pure-lockfile", "--ignore-engines", "--ignore-scripts");
        assertThat(PreviewInstallPlan.retryProductionOnly(yarnCommand, false, null, engineError))
                .contains("--production");
        assertThat(PreviewInstallPlan.retryProductionOnly(List.of("npm", "install", "--ignore-scripts"), false, null, engineError))
                .contains("--omit=dev");
        assertThat(PreviewInstallPlan.retryProductionOnly(List.of("pnpm", "install", "--no-frozen-lockfile"), false, null, engineError))
                .contains("--prod");
        // Strict mode or coordinator-managed multi-runtime mode does not mask engine errors.
        assertThat(PreviewInstallPlan.retryProductionOnly(yarnCommand, true, null, engineError)).isEmpty();
        var runtime = new PreviewRuntimeContext("node20", "/opt/node20/bin/node", "20.19.0", "yarn", "/opt/yarn.js", "1.22.22", "linux/x64");
        assertThat(PreviewInstallPlan.retryProductionOnly(yarnCommand, false, runtime, engineError)).isEmpty();
    }
}
