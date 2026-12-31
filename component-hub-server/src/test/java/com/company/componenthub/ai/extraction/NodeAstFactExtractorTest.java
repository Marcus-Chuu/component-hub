package com.company.componenthub.ai.extraction;

import com.company.componenthub.ai.application.PreviewBundleProperties;
import com.company.componenthub.ai.application.PreviewCommandRunner;
import com.company.componenthub.ai.application.ProcessPreviewCommandRunner;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;

class NodeAstFactExtractorTest {
    private final ObjectMapper json = new ObjectMapper();
    private final JavaStaticFactExtractor javaFallback = new JavaStaticFactExtractor();

    @Test
    void fallsBackToJavaStaticExtractorWhenNodeCommandFails() {
        PreviewBundleProperties props = new PreviewBundleProperties();
        props.setTrustedBuildEnvironment(true);
        props.setNodeExecutable("node");
        PreviewCommandRunner failingRunner = (cmd, dir, stdin, stdout, stderr, timeout) -> 1;
        NodeAstFactExtractor extractor = new NodeAstFactExtractor(props, failingRunner, json, javaFallback);

        String vueSource = """
                <template><slot /></template>
                <script setup lang="ts">
                defineProps<{ title: string }>();
                </script>
                """;
        ComponentFacts facts = extractor.extract("src/components/DemoCard.vue", vueSource);
        assertThat(facts.extractionSource()).isEqualTo("JAVA_STATIC");
        assertThat(facts.props()).extracting(ComponentFacts.PropFact::name).containsExactly("title");
        assertThat(facts.slots()).extracting(ComponentFacts.SlotFact::name).containsExactly("default");
    }

    @Test
    void returnsEmptyFactsWithoutSpawningProcessForPlainTextInput() {
        PreviewBundleProperties props = new PreviewBundleProperties();
        PreviewCommandRunner failIfCalled = (cmd, dir, stdin, stdout, stderr, timeout) -> {
            throw new AssertionError("Should not spawn Node for non-code input");
        };
        NodeAstFactExtractor extractor = new NodeAstFactExtractor(props, failIfCalled, json, javaFallback);

        ComponentFacts facts = extractor.extract("source", "plain text");
        assertThat(facts.isEmpty()).isTrue();
    }

    @Test
    void extractsFullAstFactsUsingCompilerSfcWhenAvailable() {
        Path webModules = Path.of("..", "component-hub-web", "node_modules", "@vue", "compiler-sfc");
        Path localTools = Path.of("config", "preview-style-tools");
        Path toolDir = Files.exists(localTools.resolve("node_modules/@vue/compiler-sfc"))
                ? localTools
                : Path.of("..", "component-hub-web");
        assumeThat(Files.exists(toolDir.resolve("node_modules/@vue/compiler-sfc")) || Files.exists(webModules)).isTrue();

        PreviewBundleProperties props = new PreviewBundleProperties();
        props.setTrustedBuildEnvironment(true);
        props.setNodeExecutable("node");
        props.setStyleToolDirectory(toolDir.toAbsolutePath().normalize().toString());
        NodeAstFactExtractor extractor = new NodeAstFactExtractor(
                props,
                new ProcessPreviewCommandRunner(props),
                json,
                javaFallback
        );

        String vueSource = """
                <template>
                  <div><slot name="toolbar" :rows="items" /><slot /></div>
                </template>
                <script setup lang="ts">
                import { ElButton } from 'element-plus';
                interface PanelProps {
                  heading: string;
                  size?: 'sm' | 'lg';
                }
                const props = withDefaults(defineProps<PanelProps>(), { size: 'sm' });
                const emit = defineEmits<{ (e: 'refresh', page: number): void }>();
                defineExpose({ reload: () => {} });
                </script>
                <style scoped>
                :root { --panel-radius: 8px; }
                </style>
                """;

        ComponentFacts facts = extractor.extract("src/components/Panel.vue", vueSource);
        assertThat(facts.extractionSource()).isEqualTo("NODE_AST");
        assertThat(facts.framework()).isEqualTo("VUE3");
        assertThat(facts.props()).extracting(ComponentFacts.PropFact::name).containsExactly("heading", "size");
        assertThat(facts.props()).filteredOn(p -> "size".equals(p.name())).singleElement()
                .satisfies(p -> {
                    assertThat(p.defaultValue()).contains("sm");
                    assertThat(p.optionalValues()).contains("sm / lg");
                });
        assertThat(facts.events()).extracting(ComponentFacts.EventFact::name).containsExactly("refresh");
        assertThat(facts.slots()).extracting(ComponentFacts.SlotFact::name).containsExactly("toolbar", "default");
        assertThat(facts.methods()).extracting(ComponentFacts.MethodFact::name).containsExactly("reload");
        assertThat(facts.cssVariables()).extracting(ComponentFacts.CssVarFact::name).contains("--panel-radius");
        assertThat(facts.dependencies()).containsExactly("element-plus");
    }
}
