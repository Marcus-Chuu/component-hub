package com.company.componenthub.ai.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProcessPreviewCommandRunnerTest {
    @Test void configuredSandboxIsMandatoryAndReceivesLiteralArguments(@TempDir Path root) throws Exception {
        var properties = new PreviewBundleProperties();
        properties.setSandboxWrapper(root.resolve("missing-wrapper").toString());
        var runner = new ProcessPreviewCommandRunner(properties);
        assertThatThrownBy(() -> runner.isolatedCommand(java.util.List.of("node", "file with spaces.js"), root, null))
                .isInstanceOf(java.io.IOException.class);
        Path wrapper = root.resolve("sandbox-wrapper"); Files.writeString(wrapper, "test wrapper");
        wrapper.toFile().setExecutable(true);
        properties.setSandboxWrapper(wrapper.toString());
        assertThat(runner.isolatedCommand(java.util.List.of("node", "file with spaces.js", "$(literal)"), root, null))
                .containsExactly(wrapper.toString(),root.toAbsolutePath().normalize().toString(),"node","file with spaces.js","$(literal)");
    }
    @Test void selectedRuntimeControlsActualProcessNodePathAndCli(@TempDir Path root) throws Exception {
        String name = System.getProperty("os.name", "").toLowerCase().contains("win") ? "node.exe" : "node";
        Path node = java.util.Arrays.stream(System.getenv("PATH").split(java.util.regex.Pattern.quote(java.io.File.pathSeparator)))
                .map(Path::of).map(directory -> directory.resolve(name)).filter(Files::isRegularFile).findFirst().orElse(null);
        org.junit.jupiter.api.Assumptions.assumeTrue(node != null, "Node is required for the process integration check");
        node = node.toRealPath();
        Path cli = root.resolve("controlled-manager.cjs");
        Files.writeString(cli, "console.log(JSON.stringify({node:process.execPath,path:process.env.PATH,args:process.argv.slice(2),secret:process.env.COMPONENT_HUB_AI_API_KEY||null}))");
        var runtime = new PreviewRuntimeContext("installed", node.toString(), "24.0.0", "npm", cli.toString(), "11.0.0", "test");
        var properties = new PreviewBundleProperties(); properties.setTrustedBuildEnvironment(true);
        var runner = new ProcessPreviewCommandRunner(properties);
        Path input = root.resolve("stdin"); Files.writeString(input, "");
        Path output = root.resolve("stdout");
        assertThat(runner.run(java.util.List.of("npm", "install", "--ignore-scripts"), root, input, output,
                root.resolve("stderr"), java.time.Duration.ofSeconds(15), runtime)).isZero();
        var result = new com.fasterxml.jackson.databind.ObjectMapper().readTree(Files.readString(output));
        assertThat(Path.of(result.path("node").asText()).toRealPath()).isEqualTo(node);
        assertThat(result.path("path").asText()).startsWith(node.getParent() + java.io.File.pathSeparator);
        assertThat(result.path("args").toString()).contains("install", "--ignore-scripts");
        assertThat(result.path("secret").isNull()).isTrue();
    }
    @Test
    void keepsOnlyRequiredProcessVariablesAndDisablesLifecycleScripts() {
        Map<String, String> environment = new HashMap<>();
        environment.put("PATH", "/usr/bin");
        environment.put("HOME", "/home/service");
        environment.put("COMPONENT_HUB_AI_API_KEY", "secret");
        environment.put("JAVA_TOOL_OPTIONS", "-javaagent:unexpected.jar");

        ProcessPreviewCommandRunner.restrictEnvironment(environment);

        assertThat(environment).containsEntry("PATH", "/usr/bin");
        assertThat(environment).doesNotContainKeys("HOME", "COMPONENT_HUB_AI_API_KEY", "JAVA_TOOL_OPTIONS");
        assertThat(environment).containsEntry("npm_config_ignore_scripts", "true");
        assertThat(environment).containsEntry("YARN_ENABLE_SCRIPTS", "false");
    }

    @Test void injectsOnlyControlledPackageConfiguration(@TempDir Path root) throws Exception {
        var properties = new PreviewBundleProperties();
        properties.setRegistry("https://npm.internal/group/");
        Path config = root.resolve("preview.npmrc"); Files.writeString(config, "");
        properties.setNpmUserconfig(config.toString());
        properties.setCacheDirectory(root.resolve("cache").toString());
        var runner = new ProcessPreviewCommandRunner(properties);
        Map<String, String> environment = new HashMap<>();
        environment.put("API_KEY", "secret");
        ProcessPreviewCommandRunner.restrictEnvironment(environment);
        runner.configurePackageEnvironment(environment);
        assertThat(environment).doesNotContainKey("API_KEY");
        assertThat(environment).containsEntry("npm_config_registry", properties.getRegistry())
                .containsEntry("YARN_NPM_REGISTRY_SERVER", properties.getRegistry())
                .containsEntry("npm_config_userconfig", config.toString())
                .containsEntry("npm_config_ignore_scripts", "true").containsEntry("YARN_ENABLE_SCRIPTS", "false")
                .containsEntry("YARN_NODE_LINKER", "node-modules").containsEntry("CI", "true")
                .containsEntry("YARN_ENABLE_IMMUTABLE_INSTALLS", "false")
                .doesNotContainKey("npm_config_engine_strict");
        properties.setStrictLockfile(false);
        runner.configurePackageEnvironment(environment);
        assertThat(environment).containsEntry("npm_config_engine_strict", "false");
    }
    @Test void rejectsCredentialsAndInvalidRegistryUrls() {
        var properties = new PreviewBundleProperties();
        var runner = new ProcessPreviewCommandRunner(properties);
        for (String registry : java.util.List.of("file:///tmp/npm", "https://user:pass@npm.local/", "http://npm.local/?token=secret", "not a url")) {
            properties.setRegistry(registry);
            assertThatThrownBy(() -> runner.configurePackageEnvironment(new HashMap<>())).isInstanceOf(java.io.IOException.class);
        }
    }
}
