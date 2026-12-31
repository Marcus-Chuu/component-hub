package com.company.componenthub.ai.extraction;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JavaStaticFactExtractorTest {
    private final JavaStaticFactExtractor extractor = new JavaStaticFactExtractor();

    @Test
    void extractsVue3ScriptSetupWithAuxiliaryTypesAndCssVars() {
        String context = """
                --- src/components/SmartBadge/index.vue ---
                <template>
                  <span class="badge"><slot name="prefix" :count="count" /><slot /></span>
                </template>
                <script setup lang="ts">
                import dayjs from 'dayjs';
                import type { BadgeProps } from './types';

                const props = withDefaults(defineProps<BadgeProps>(), {
                  count: 0,
                });
                const emit = defineEmits<{
                  (e: 'click', event: MouseEvent): void;
                }>();
                const visible = defineModel<boolean>('visible');
                const focus = () => {};
                defineExpose({ focus });
                </script>
                <style scoped>
                .badge { color: var(--badge-color, #1677ff); }
                </style>

                --- src/components/SmartBadge/types.ts ---
                export interface BadgeProps {
                  label: string;
                  count?: number;
                  variant?: 'primary' | 'danger';
                }
                """;

        ComponentFacts facts = extractor.extract("src/components/SmartBadge/index.vue", context);
        assertThat(facts.framework()).isEqualTo("VUE3");
        assertThat(facts.extractionSource()).isEqualTo("JAVA_STATIC");
        assertThat(facts.props()).extracting(ComponentFacts.PropFact::name)
                .containsExactlyInAnyOrder("label", "count", "variant", "visible");
        assertThat(facts.props()).filteredOn(p -> "count".equals(p.name())).singleElement()
                .satisfies(p -> {
                    assertThat(p.defaultValue()).isEqualTo("0");
                    assertThat(p.required()).isFalse();
                });
        assertThat(facts.events()).extracting(ComponentFacts.EventFact::name)
                .containsExactlyInAnyOrder("click", "update:visible");
        assertThat(facts.slots()).extracting(ComponentFacts.SlotFact::name)
                .containsExactlyInAnyOrder("prefix", "default");
        assertThat(facts.methods()).extracting(ComponentFacts.MethodFact::name).containsExactly("focus");
        assertThat(facts.cssVariables()).extracting(ComponentFacts.CssVarFact::name).contains("--badge-color");
        assertThat(facts.dependencies()).containsExactly("dayjs");
    }

    @Test
    void extractsReactPropsSlotsMethodsAndImports() {
        String reactSource = """
                import { Button } from 'antd';
                import type { ReactNode } from 'react';

                export interface ModalCardProps {
                  title: string;
                  open?: boolean;
                  onClose?: () => void;
                  children?: ReactNode;
                }

                export const ModalCard = ({ title, open = false, onClose, children }: ModalCardProps) => {
                  useImperativeHandle(ref, () => ({ reset }));
                  return <div>{title}<Button onClick={onClose} />{children}</div>;
                };
                """;

        ComponentFacts facts = extractor.extract("src/components/ModalCard.tsx", reactSource);
        assertThat(facts.framework()).isEqualTo("REACT");
        assertThat(facts.props()).extracting(ComponentFacts.PropFact::name)
                .containsExactlyInAnyOrder("title", "open", "onClose", "children");
        assertThat(facts.slots()).extracting(ComponentFacts.SlotFact::name).containsExactly("default");
        assertThat(facts.methods()).extracting(ComponentFacts.MethodFact::name).containsExactly("reset");
        assertThat(facts.dependencies()).containsExactlyInAnyOrder("antd", "react");
    }
}
