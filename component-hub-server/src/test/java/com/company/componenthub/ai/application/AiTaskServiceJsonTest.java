package com.company.componenthub.ai.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AiTaskServiceJsonTest {
    /**
     * JSON 序列化器
     */
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void convertsModelArrayFieldToCommaSeparatedText() throws Exception {
        JsonNode root = objectMapper.readTree("""
                {"props":[{"optionalValues":["small","default","large"]}]}
                """);

        AiTaskService.coerceTextField(root.path("props"), "optionalValues");

        assertThat(root.path("props").get(0).path("optionalValues").asText())
                .isEqualTo("small, default, large");
    }

    @Test
    void keepsExistingTextFieldUnchanged() throws Exception {
        JsonNode root = objectMapper.readTree("""
                {"props":[{"optionalValues":"small | large"}]}
                """);

        AiTaskService.coerceTextField(root.path("props"), "optionalValues");

        assertThat(root.path("props").get(0).path("optionalValues").asText())
                .isEqualTo("small | large");
    }

    @Test
    void usesRequestedBusinessTypeAndFallsBackToBase() {
        assertThat(AiTaskService.normalizeComponentType("business")).isEqualTo("BUSINESS");
        assertThat(AiTaskService.normalizeComponentType("SELECT")).isEqualTo("BASE");
        assertThat(AiTaskService.normalizeComponentType(null)).isEqualTo("BASE");
    }
}
