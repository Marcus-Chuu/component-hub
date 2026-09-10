package com.company.componenthub.ai.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RuleDraftParserTest {
    /**
     * 被测规则解析器
     */
    private final RuleDraftParser parser = new RuleDraftParser();

    @Test
    void extractsPropsEventsAndSourceExample() {
        var draft = parser.parse("Button.vue", "BASE", """
                interface Props {
                  type?: string;
                  disabled: boolean;
                }
                emit('click')
                emit('change')
                """);

        assertThat(draft.code()).isEqualTo("Button");
        assertThat(draft.componentType()).isEqualTo("BASE");
        assertThat(draft.props()).extracting("name").contains("type", "disabled");
        assertThat(draft.events()).extracting("name").containsExactly("click", "change");
        assertThat(draft.examples()).hasSize(1);
    }

    @Test
    void createsSafeFallbackCodeForIndexFile() {
        var draft = parser.parse("src/components/index.tsx", "BUSINESS", "export default () => null");

        assertThat(draft.code()).isEqualTo("Component");
        assertThat(draft.name()).isEqualTo("Component 业务组件");
        assertThat(draft.examples().getFirst().framework()).isEqualTo("REACT");
    }
}
