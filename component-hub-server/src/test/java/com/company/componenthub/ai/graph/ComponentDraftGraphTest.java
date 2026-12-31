package com.company.componenthub.ai.graph;

import com.company.componenthub.ai.application.RuleDraftParser;
import com.company.componenthub.ai.extraction.JavaStaticFactExtractor;
import com.company.componenthub.ai.model.ModelCallException;
import com.company.componenthub.ai.model.ModelGateway;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CancellationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ComponentDraftGraphTest {
    private final ObjectMapper json = new ObjectMapper();
    private final RuleDraftParser rules = new RuleDraftParser();

    private ComponentDraftGraph createGraph(ModelGateway gateway) {
        return new ComponentDraftGraph(
                gateway,
                rules,
                json,
                new JavaStaticFactExtractor(),
                ExampleSyntaxValidator.javaOnly(),
                new DraftFactReconciler()
        );
    }

    @Test
    void injectsFactAnchorIntoGuidanceAndReconcilesMissingPropsInSingleLlmCall() throws Exception {
        ModelGateway gateway = mock(ModelGateway.class);
        when(gateway.managesCallLifecycle()).thenReturn(true);
        when(gateway.generate(anyString(), anyString(), eq("deepseek-chat"))).thenReturn("""
                {
                  "name": "状态徽标",
                  "code": "StatusBadge",
                  "componentType": "BASE",
                  "summary": "展示状态标签",
                  "usageGuide": "传入 status 属性即可",
                  "props": [{"name": "status", "description": "状态", "dataType": "string", "required": true}],
                  "examples": [{"title": "基础用法", "framework": "VUE3", "sourceCode": "<template><StatusBadge status=\\"ok\\" /></template>"}]
                }
                """);

        String vueSource = """
                <template><span class="sb"><slot /></span></template>
                <script setup lang="ts">
                defineProps<{ status: string; size?: 'sm' | 'md' }>();
                const emit = defineEmits<{ (e: 'click'): void }>();
                </script>
                """;

        ComponentDraftGraph graph = createGraph(gateway);
        ComponentDraftGraph.Outcome outcome = graph.execute(
                "src/components/StatusBadge.vue",
                "BASE",
                vueSource,
                "基础提示",
                "deepseek-chat",
                System.nanoTime() + Duration.ofMinutes(2).toNanos()
        );

        assertThat(outcome.mode()).isEqualTo("MODEL");
        assertThat(outcome.draft().props()).extracting(p -> p.name()).containsExactlyInAnyOrder("status", "size");
        assertThat(outcome.draft().events()).extracting(e -> e.name()).containsExactly("click");
        assertThat(outcome.draft().slots()).extracting(s -> s.name()).containsExactly("default");
        verify(gateway, times(1)).generate(eq(vueSource), contains("静态代码事实锚点"), eq("deepseek-chat"));
    }

    @Test
    void repairsBrokenExampleOnceWithinBudgetWhenDeadlineAllows() throws Exception {
        ModelGateway gateway = mock(ModelGateway.class);
        when(gateway.managesCallLifecycle()).thenReturn(true);
        when(gateway.generate(anyString(), anyString(), eq("qwen"))).thenReturn("""
                {
                  "name": "按钮",
                  "code": "SmartButton",
                  "componentType": "BASE",
                  "summary": "按钮组件",
                  "examples": [{"title": "基础用法", "framework": "VUE3", "sourceCode": "<template><SmartButton /></wrong>"}]
                }
                """);
        when(gateway.generateWithSystem(contains("示例代码修复助手"), anyString(), anyString(), eq("qwen"))).thenReturn("""
                {"examples":[{"title":"基础用法","framework":"VUE3","description":"修复后","sourceCode":"<template><SmartButton /></template>","sortNo":1}]}
                """);

        ComponentDraftGraph graph = createGraph(gateway);
        ComponentDraftGraph.Outcome outcome = graph.execute(
                "SmartButton.vue",
                "BASE",
                "<template><button /></template>",
                "hint",
                "qwen",
                System.nanoTime() + Duration.ofSeconds(60).toNanos()
        );

        assertThat(outcome.mode()).isEqualTo("MODEL");
        assertThat(outcome.draft().examples().get(0).sourceCode()).isEqualTo("<template><SmartButton /></template>");
        assertThat(outcome.warnings()).isEmpty();
        verify(gateway, times(1)).generateWithSystem(anyString(), anyString(), anyString(), eq("qwen"));
    }

    @Test
    void skipsSecondLlmCallWhenRemainingBudgetWindowIsTooTightForIntranetModel() throws Exception {
        ModelGateway gateway = mock(ModelGateway.class);
        when(gateway.managesCallLifecycle()).thenReturn(true);
        when(gateway.generate(anyString(), anyString(), eq("qwen"))).thenReturn("""
                {
                  "name": "按钮",
                  "code": "SmartButton",
                  "componentType": "BASE",
                  "examples": [{"title": "基础用法", "framework": "VUE3", "sourceCode": "<template><SmartButton />"}]
                }
                """);

        ComponentDraftGraph graph = createGraph(gateway);
        ComponentDraftGraph.Outcome outcome = graph.execute(
                "SmartButton.vue",
                "BASE",
                "<template><button /></template>",
                "hint",
                "qwen",
                System.nanoTime() + Duration.ofSeconds(5).toNanos()
        );

        assertThat(outcome.mode()).isEqualTo("MODEL");
        assertThat(outcome.warnings()).anyMatch(w -> w.contains("跳过二次修复"));
        verify(gateway, times(0)).generateWithSystem(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void enrichesRuleFallbackWithExtractedAstFactsWhenModelFails() throws Exception {
        ModelGateway gateway = mock(ModelGateway.class);
        when(gateway.managesCallLifecycle()).thenReturn(true);
        when(gateway.check()).thenReturn(new ModelGateway.ModelHealth(false, "disabled"));
        when(gateway.generate(anyString(), anyString(), anyString()))
                .thenThrow(new ModelCallException(ModelCallException.Kind.EXECUTION_TIMEOUT, "timeout"));

        String reactCode = """
                import { Tag } from 'antd';
                export interface PillProps { text: string; closable?: boolean; }
                export const Pill = ({ text }: PillProps) => <Tag>{text}</Tag>;
                """;

        ComponentDraftGraph graph = createGraph(gateway);
        ComponentDraftGraph.Outcome outcome = graph.execute(
                "src/components/Pill.tsx",
                "BASE",
                reactCode,
                "hint",
                "qwen",
                System.nanoTime() + Duration.ofSeconds(60).toNanos()
        );

        assertThat(outcome.mode()).isEqualTo("RULE_FALLBACK");
        assertThat(outcome.draft().props()).extracting(p -> p.name()).containsExactlyInAnyOrder("text", "closable");
        assertThat(outcome.draft().dependencies()).extracting(d -> d.packageName()).contains("antd");
    }

    @Test
    void propagatesCancellationWithoutFallingBackToRules() {
        ModelGateway gateway = mock(ModelGateway.class);
        when(gateway.managesCallLifecycle()).thenReturn(true);
        when(gateway.generate(anyString(), anyString(), anyString()))
                .thenThrow(new CancellationException("user cancelled"));

        ComponentDraftGraph graph = createGraph(gateway);
        assertThatThrownBy(() -> graph.execute(
                "SmartButton.vue",
                "BASE",
                "<template><button /></template>",
                "hint",
                "qwen",
                System.nanoTime() + Duration.ofSeconds(60).toNanos()
        )).isInstanceOf(CancellationException.class);
    }
}
