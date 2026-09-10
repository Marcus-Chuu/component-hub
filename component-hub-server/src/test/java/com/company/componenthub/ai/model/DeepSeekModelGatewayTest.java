package com.company.componenthub.ai.model;

import com.company.componenthub.ai.tools.RepoFileReader;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DeepSeekModelGatewayTest {
    @Test
    void exposesOnlyEnabledConfiguredModels() {
        AiModelProperties properties = new AiModelProperties();
        AiModelProperties.ModelOption chat = option("model-chat", "Chat", true);
        AiModelProperties.ModelOption disabled = option("model-disabled", "Disabled", false);
        properties.setModels(List.of(chat, disabled));
        properties.setApiKeys(List.of("key-1", "key-2"));

        DeepSeekModelGateway gateway = new DeepSeekModelGateway(properties, new DefaultResourceLoader(), new RepoFileReader(),
                "https://model.example", "key-1", "legacy-model", "placeholder");

        assertThat(gateway.models()).containsExactly(new ModelGateway.ModelOption("model-chat", "Chat"));
        assertThat(gateway.defaultModelName()).isEqualTo("model-chat");
        assertThat(gateway.check().available()).isTrue();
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
