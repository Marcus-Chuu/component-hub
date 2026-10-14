package com.company.componenthub.ai.model;

import com.company.componenthub.ai.tools.RepoFileReader;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class DeepSeekModelGatewayTest {
    @Test
    void exposesOnlyEnabledConfiguredModels() {
        AiModelProperties properties = new AiModelProperties();
        AiModelProperties.ModelOption flash = option("deepseek-flash", "DeepSeek V4.1 Flash", true);
        AiModelProperties.ModelOption pro = option("deepseek-v4-pro", "DeepSeek V4 Pro", true);
        AiModelProperties.ModelOption disabled = option("model-disabled", "Disabled", false);
        properties.setModels(List.of(flash, pro, disabled));
        properties.setApiKeys(List.of("key-1", "key-2"));

        DeepSeekModelGateway gateway = new DeepSeekModelGateway(properties, new DefaultResourceLoader(), new RepoFileReader(),
                "https://model.example", "key-1", "legacy-model", "placeholder");

        assertThat(gateway.models()).containsExactly(
                new ModelGateway.ModelOption("deepseek-flash", "DeepSeek V4.1 Flash"),
                new ModelGateway.ModelOption("deepseek-v4-pro", "DeepSeek V4 Pro"));
        assertThat(gateway.defaultModelName()).isEqualTo("deepseek-flash");
        assertThat(gateway.check().available()).isTrue();
        assertThatIllegalArgumentException().isThrownBy(() -> gateway.generate("source", "", "deepseek-chat"));
        assertThatIllegalArgumentException().isThrownBy(() -> gateway.generate("source", "", "deepseek-reasoner"));
    }

    @Test
    void blankModelConfigurationFallsBackToFlash() {
        var gateway = new DeepSeekModelGateway(new AiModelProperties(), new DefaultResourceLoader(), new RepoFileReader(),
                "https://model.example", "", "  ", "placeholder");
        assertThat(gateway.defaultModelName()).isEqualTo("deepseek-flash");
        assertThat(gateway.models()).extracting(ModelGateway.ModelOption::code).containsExactly("deepseek-flash");
    }

    @Test
    void v4OptionsUseTheExactModelIdAndDisableThinkingForToolCompatibility() {
        for (String model : List.of("deepseek-flash", "deepseek-v4-pro", "deepseek-v4-flash")) {
            var options = DeepSeekModelGateway.chatOptions(model);
            assertThat(options.getModel()).isEqualTo(model);
            assertThat(options.getTemperature()).isEqualTo(0.2);
            assertThat(options.getExtraBody()).containsEntry("thinking", java.util.Map.of("type", "disabled"));
        }
        assertThat(DeepSeekModelGateway.chatOptions("enterprise-model").getExtraBody()).isNullOrEmpty();
        assertThat(DeepSeekModelGateway.chatOptions("Qwen3.6-27B-ascend").getExtraBody()).isNullOrEmpty();
    }

    @Test
    void companyModelIdsAreNotRenamedAndQwenIsTheProductionDefault() {
        var properties = new AiModelProperties();
        properties.setModels(List.of(option("Qwen3.6-27B-ascend", "Qwen3.6-27B-ascend", true),
                option("deepseek-v4-flash", "deepseek-v4-flash", true)));
        var gateway = new DeepSeekModelGateway(properties, new DefaultResourceLoader(), new RepoFileReader(),
                "https://model.example", "", "deepseek-flash", "placeholder");
        assertThat(gateway.models()).containsExactly(new ModelGateway.ModelOption("Qwen3.6-27B-ascend", "Qwen3.6-27B-ascend"),
                new ModelGateway.ModelOption("deepseek-v4-flash", "deepseek-v4-flash"));
        assertThat(gateway.defaultModelName()).isEqualTo("Qwen3.6-27B-ascend");
    }

    @Test
    void recognizesQuotaAndAuthenticationFailuresForKeyFailover() {
        assertThat(DeepSeekModelGateway.isKeyFailure(new RuntimeException("HTTP 429 rate limit"))).isTrue();
        assertThat(DeepSeekModelGateway.isKeyFailure(new RuntimeException("insufficient balance"))).isTrue();
        assertThat(DeepSeekModelGateway.isKeyFailure(new RuntimeException("invalid response json"))).isFalse();
    }

    private AiModelProperties.ModelOption option(String code, String name, boolean enabled) {
        AiModelProperties.ModelOption option = new AiModelProperties.ModelOption();
        option.setCode(code);
        option.setName(name);
        option.setEnabled(enabled);
        return option;
    }
}
