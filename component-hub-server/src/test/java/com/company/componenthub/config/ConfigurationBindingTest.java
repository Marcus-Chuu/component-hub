package com.company.componenthub.config;

import com.company.componenthub.ai.application.AutoDraftProperties;
import com.company.componenthub.ai.application.PreviewBundleProperties;
import com.company.componenthub.ai.application.PreviewDemoProperties;
import com.company.componenthub.ai.application.PreviewRuntimeProperties;
import com.company.componenthub.ai.model.AiModelProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import java.time.Duration;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

/** 真实 Spring Binder 契约，验证生成的访问器继续支持配置绑定和原有校验。 */
class ConfigurationBindingTest {
    private <T> T bind(String prefix, T target, Map<String,Object> values) {
        new Binder(new MapConfigurationPropertySource(values)).bind(prefix, Bindable.ofInstance(target));
        return target;
    }

    @Test void modelsAndNestedExecutionOptionsKeepTheirBindingNames() {
        var value = bind("component-hub.ai",new AiModelProperties(),Map.of(
                "component-hub.ai.models[0].code","company-model",
                "component-hub.ai.models[0].streaming","true",
                "component-hub.ai.execution.concurrency","2",
                "component-hub.ai.execution.queue-timeout","15m"));
        assertThat(value.getModels().getFirst().getCode()).isEqualTo("company-model");
        assertThat(value.getModels().getFirst().isStreaming()).isTrue();
        assertThat(value.getExecution().getConcurrency()).isEqualTo(2);
        assertThat(value.getExecution().getQueueTimeout()).isEqualTo(Duration.ofMinutes(15));
        value.getExecution().validate();
    }

    @Test void runtimeProfilesKeepNestedMapsAndExplicitBounds() {
        var value = bind("component-hub.preview.runtime",new PreviewRuntimeProperties(),Map.of(
                "component-hub.preview.runtime.enabled","true",
                "component-hub.preview.runtime.max-adjustments","20",
                "component-hub.preview.runtime.profiles[0].id","node20",
                "component-hub.preview.runtime.profiles[0].node-executable","/opt/node20/bin/node",
                "component-hub.preview.runtime.profiles[0].package-managers.npm","/opt/npm/cli.js"));
        assertThat(value.isEnabled()).isTrue();
        assertThat(value.getMaxAdjustments()).isEqualTo(2);
        assertThat(value.getProfiles().getFirst().getId()).isEqualTo("node20");
        assertThat(value.getProfiles().getFirst().getPackageManagers()).containsEntry("npm","/opt/npm/cli.js");
    }

    @Test void previewAndScanValidationStillRunDuringBinding() {
        var demo = bind("component-hub.preview.demo",new PreviewDemoProperties(),Map.of(
                "component-hub.preview.demo.enabled","false",
                "component-hub.preview.demo.model","  company-model  ",
                "component-hub.preview.demo.validation-timeout","20m"));
        assertThat(demo.isEnabled()).isFalse();
        assertThat(demo.getModel()).isEqualTo("company-model");
        assertThat(demo.getValidationTimeout()).isEqualTo(Duration.ofMinutes(5));
        var bundle = bind("component-hub.preview.bundle",new PreviewBundleProperties(),Map.of(
                "component-hub.preview.bundle.strict-lockfile","false",
                "component-hub.preview.bundle.registry"," https://npm.internal/ "));
        assertThat(bundle.isStrictLockfile()).isFalse();
        assertThat(bundle.getRegistry()).isEqualTo("https://npm.internal/");
        var scan = bind("component-hub.ai.auto-draft",new AutoDraftProperties(),Map.of(
                "component-hub.ai.auto-draft.max-components","-1"));
        assertThat(scan.getMaxComponents()).isEqualTo(1);
    }
}
