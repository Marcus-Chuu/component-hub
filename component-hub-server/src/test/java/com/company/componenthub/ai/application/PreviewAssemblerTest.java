package com.company.componenthub.ai.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PreviewAssemblerTest {
    /**
     * 被测预览组装器
     */
    private final PreviewAssembler assembler = new PreviewAssembler();

    /**
     * 规则解析器
     */
    private final RuleDraftParser parser = new RuleDraftParser();

    @Test
    void buildsRepositoryPreviewWithEntryAndRelatedFiles() {
        String context = """
                --- src/components/Select/index.vue ---
                <script setup lang="ts">
                import type { SelectOption } from './types'
                defineProps<{ options: SelectOption[] }>()
                </script>
                <template><select><option v-for="item in options">{{ item.label }}</option></select></template>

                --- src/components/Select/types.ts ---
                export interface SelectOption { label: string; value: string }
                """;
        var draft = parser.parse("src/components/Select/index.vue", "BASE", context);

        var preview = assembler.assemble("src/components/Select/index.vue", context, draft, false);

        assertThat(preview).isNotNull();
        assertThat(preview.entryFile()).isEqualTo("src/components/Select/index.vue");
        assertThat(preview.files()).containsKeys("src/components/Select/index.vue", "src/components/Select/types.ts");
    }

    @Test
    void reportsExternalModulesThatAreNotAvailableInSandbox() {
        String source = """
                <script setup>
                import dayjs from 'dayjs'
                </script>
                <template><span>{{ dayjs().format('HH:mm') }}</span></template>
                """;
        var draft = parser.parse("Clock.vue", "BASE", source);

        var preview = assembler.assemble("Clock.vue", source, draft, true);

        assertThat(preview.warnings()).anyMatch(item -> item.contains("dayjs"));
        assertThat(preview.warnings()).anyMatch(item -> item.contains("单文件"));
    }

    @Test
    void acceptsReactEntry() {
        var draft = parser.parse("Button.tsx", "BASE", "export const Button = () => null");

        assertThat(assembler.assemble("Button.tsx", "export const Button = () => null", draft, true).entryFile()).isEqualTo("Button.tsx");
    }

    @Test
    void warnsAboutRepositoryFilesMissingFromThePackage() {
        String context = """
                --- src/components/Button/index.vue ---
                <script setup>
                import { useClick } from '../../hooks/useClick'
                import Icon from '../../assets/icon.svg'
                import { label } from './labels'
                </script>
                <template><button><Icon /></button></template>

                --- src/components/Button/labels.ts ---
                export const label = '按钮'
                """;
        var draft = parser.parse("src/components/Button/index.vue", "BASE", context);

        var preview = assembler.assemble("src/components/Button/index.vue", context, draft, false);

        assertThat(preview.warnings()).anyMatch(item -> item.contains("../../hooks/useClick"));
        assertThat(preview.warnings()).noneMatch(item -> item.contains("icon.svg"));
        assertThat(preview.warnings()).noneMatch(item -> item.contains("./labels"));
    }

    @Test
    void reportsExternalModulesThatAreNotVendoredInTheSandbox() {
        String context = """
                --- src/components/Grid/index.vue ---
                <script setup>
                import { debounce } from 'lodash-es'
                import { createPinia } from 'pinia'
                import { computed } from 'vue'
                </script>
                <template><div /></template>
                """;
        var draft = parser.parse("src/components/Grid/index.vue", "BASE", context);

        var preview = assembler.assemble("src/components/Grid/index.vue", context, draft, false);

        assertThat(preview.warnings()).anyMatch(item -> item.contains("lodash-es") && item.contains("pinia"));
        assertThat(preview.warnings()).noneMatch(item -> item.contains("vue、") || item.contains("、vue"));
    }
}
