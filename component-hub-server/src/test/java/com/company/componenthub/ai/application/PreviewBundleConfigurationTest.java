package com.company.componenthub.ai.application;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.assertThat;

class PreviewBundleConfigurationTest {
    @Test void bindsOperatorProvisionedRuntimeProfiles() throws Exception {
        var environment = new MockEnvironment();
        for (var source : new YamlPropertySourceLoader().load("runtimes", new FileSystemResource("config/preview-runtimes.example.yml"))) {
            environment.getPropertySources().addFirst(source);
        }
        var properties = Binder.get(environment).bind("component-hub.preview.runtime", PreviewRuntimeProperties.class).get();
        assertThat(properties.isEnabled()).isTrue();
        assertThat(properties.isAiRecovery()).isTrue();
        assertThat(properties.getMaxAdjustments()).isEqualTo(2);
        assertThat(properties.getProfiles()).extracting(PreviewRuntimeProperties.Profile::getId).containsExactly("node22", "node24");
        assertThat(properties.getProfiles().getFirst().getPackageManagers()).containsEntry("npm", "/opt/preview-runtimes/node22/lib/node_modules/npm/bin/npm-cli.js");
        assertThat(properties.getProfiles().getFirst().getAliases()).contains("lts/*", "lts/jod");
    }
    @Test void bindsDeliverableIntranetConfigurationOverlay() throws Exception {
        var environment = new MockEnvironment();
        for (var source : new YamlPropertySourceLoader().load("preview", new FileSystemResource("config/preview-build.example.yml"))) {
            environment.getPropertySources().addFirst(source);
        }
        var properties = Binder.get(environment).bind("component-hub.preview.bundle", PreviewBundleProperties.class).get();
        assertThat(properties.getInstallCommand()).isEmpty();
        assertThat(properties.getRegistry()).isEqualTo("http://npm.internal/repository/npm-group/");
        assertThat(properties.getLogDirectory()).isEqualTo("/home/logs/component-hub/preview-build");
        assertThat(properties.isStrictLockfile()).isFalse();
        assertThat(properties.isTrustedBuildEnvironment()).isFalse();
        assertThat(properties.getExecutable()).isEqualTo("/opt/preview-tools/node_modules/.bin/esbuild");
        assertThat(properties.getNodeExecutable()).isEqualTo("node");
        assertThat(properties.getStyleToolDirectory()).isEqualTo("/opt/preview-style-tools");
    }
}
