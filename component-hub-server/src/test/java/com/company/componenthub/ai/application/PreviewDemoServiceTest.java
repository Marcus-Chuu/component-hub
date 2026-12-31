package com.company.componenthub.ai.application;

import com.company.componenthub.ai.model.ModelGateway;
import com.company.componenthub.component.dto.CatalogDtos;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PreviewDemoServiceTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ENTRY = "src/components/Upload.vue";
    private static final String DEMO = """
            <template><section><PreviewTarget v-bind="targetProps" v-on="targetListeners"><template #default>{{ previewSlots.default || '选择文件' }}</template></PreviewTarget></section></template>
            <script>
            import PreviewTarget from '../src/components/Upload.vue';
            export default {
              components: { PreviewTarget },
              props: {previewProps: {type:Object,default:()=>({})}, previewListeners:{type:Object,default:()=>({})}, previewSlots:{type:Object,default:()=>({})}},
              data() { return { files: [{name:'合同.pdf',status:'success'}] } },
              computed: {
                targetProps() { return {fileList: this.files, httpRequest: this.mockUpload, ...this.previewProps} },
                targetListeners() { return { ...this.previewListeners } }
              },
              methods: { mockUpload(request) { request.onProgress({percent:50}); request.onSuccess({mock:true}); } }
            };
            </script><style scoped>section { padding: 16px; }</style>
            """;

    private CatalogDtos.ComponentPreview preview(int major) {
        return new CatalogDtos.ComponentPreview(ENTRY, Map.of(ENTRY, "<template><button>真实上传组件</button></template>",
                PreviewRuntimeDetector.FILE, "{\"vueMajor\":" + major + "}"), "", List.of());
    }

    private PreviewBundleProperties bundle(Path root) {
        var bundle = new PreviewBundleProperties();
        bundle.setTrustedBuildEnvironment(true);
        bundle.setInstallDependencies(false);
        bundle.setStyleToolDirectory(Path.of("config/preview-style-tools").toAbsolutePath().toString());
        bundle.setLogDirectory(root.resolve("logs").toString());
        return bundle;
    }

    private ModelGateway model(String source) throws Exception {
        var model = mock(ModelGateway.class);
        when(model.defaultModelName()).thenReturn("test-model");
        when(model.generatePreviewDemo(anyString(), anyString(), eq("test-model")))
                .thenReturn(JSON.writeValueAsString(Map.of("source", source, "description", "模拟上传演示")));
        return model;
    }

    private void prepare(Path root) throws Exception {
        Files.createDirectories(root.resolve("src/components"));
        Files.writeString(root.resolve("package.json"), "{\"dependencies\":{\"vue\":\"^2.6.14\"}}");
        Files.writeString(root.resolve(ENTRY), "<template><button>真实上传组件</button></template>");
    }

    /** 只有真实编译验收依赖本机 Node 和已安装的 Vue 编译器，普通逻辑测试不依赖 npm 工具。 */
    private static void requiresRealCompiler() {
        assumeTrue(Files.isRegularFile(Path.of("config/preview-style-tools/node_modules/@vue/compiler-sfc/package.json")),
                "可选 SFC 编译验收需先在 config/preview-style-tools 安装依赖");
        String binary = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win") ? "node.exe" : "node";
        boolean nodeAvailable = java.util.Arrays.stream(System.getenv().getOrDefault("PATH", "")
                        .split(java.util.regex.Pattern.quote(java.io.File.pathSeparator)))
                .filter(path -> !path.isBlank()).map(Path::of).anyMatch(path -> Files.isRegularFile(path.resolve(binary)));
        assumeTrue(nodeAvailable, "可选 SFC 编译验收需要 PATH 中的 Node.js");
    }

    @ParameterizedTest @ValueSource(ints = {2, 3})
    void generatesAndReallyCompilesAnSfcImportingTheActualComponent(int major, @TempDir Path root) throws Exception {
        requiresRealCompiler();
        prepare(root);
        Files.writeString(root.resolve("package.json"), "{\"dependencies\":{\"vue\":\"^" + major + ".6.0\"}}");
        var bundle = bundle(root);
        var model = model(DEMO);
        var runner = new ProcessPreviewCommandRunner(bundle);
        var result = new PreviewVendorBundler(bundle, runner, new PreviewDependencyInstaller(bundle, runner), null,
                new PreviewDemoService(new PreviewDemoProperties(), bundle, model, runner)).enrich(preview(major), root);
        assertThat(result.warnings()).isEmpty();
        assertThat(result.entryFile()).isEqualTo(ENTRY);
        var metadata = JSON.readTree(result.files().get(PreviewDemoService.METADATA));
        String demoEntry = metadata.path("entryFile").asText();
        assertThat(metadata.path("componentEntry").asText()).isEqualTo(ENTRY);
        assertThat(result.files().get(demoEntry)).contains("import PreviewTarget", "fileList", "httpRequest", "onProgress", "onSuccess");
        assertThat(Files.readString(root.resolve(demoEntry))).isEqualTo(DEMO.strip());
        assertThat(Files.readString(root.resolve(ENTRY))).contains("真实上传组件");
        assertThat(ComponentFileDetector.inspect(demoEntry, DEMO).component()).isFalse();
        var context = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(model).generatePreviewDemo(anyString(), context.capture(), eq("test-model"));
        assertThat(JSON.readTree(context.getValue()).path("vueMajor").asInt()).isEqualTo(major);
        try (var snapshot = PreviewRuntimeWorkspace.capture(root, root.resolveSibling(root.getFileName() + "-cache").toString())) {
            assertThat(Files.exists(snapshot.snapshot().resolve(PreviewDemoService.DIRECTORY))).isFalse();
        }
    }

    @ParameterizedTest @ValueSource(strings = {"external-import", "setup", "broken-template", "missing-protocol", "no-real-target", "fetch", "external-style", "dynamic-import"})
    void rejectsInvalidOutputAndPreservesOriginalPreview(String fault, @TempDir Path root) throws Exception {
        requiresRealCompiler();
        prepare(root);
        String source = switch (fault) {
            case "external-import" -> DEMO.replace("../src/components/Upload.vue", "unapproved-package");
            case "setup" -> DEMO.replace("<script>", "<script setup>");
            case "broken-template" -> DEMO.replace("</section>", "</p>");
            case "missing-protocol" -> DEMO.replace("previewProps:", "otherProps:");
            case "no-real-target" -> DEMO.replace("<PreviewTarget v-bind=", "<div v-bind=").replace("</PreviewTarget>", "</div>");
            case "fetch" -> DEMO.replace("request.onSuccess({mock:true});", "fetch('/upload');");
            case "external-style" -> DEMO.replace("padding: 16px;", "background:url(https://example.invalid/a.png);");
            default -> DEMO.replace("request.onSuccess({mock:true});", "import('unapproved-package');");
        };
        var bundle = bundle(root);
        var original = preview(2);
        var result = new PreviewDemoService(new PreviewDemoProperties(), bundle, model(source), new ProcessPreviewCommandRunner(bundle))
                .enrich(original, root, root, null);
        assertThat(result.files()).isEqualTo(original.files());
        assertThat(result.warnings()).anyMatch(w -> w.contains("使用原组件预览"));
        assertThat(Files.exists(root.resolve(PreviewDemoService.DIRECTORY))).isFalse();
    }

    @Test void timeoutFallsBackAndDisabledGenerationNeverCallsModel(@TempDir Path root) throws Exception {
        prepare(root);
        var bundle = bundle(root);
        var props = new PreviewDemoProperties();
        props.setTimeout(Duration.ofMillis(40));
        var model = model(DEMO);
        when(model.generatePreviewDemo(anyString(), anyString(), anyString())).thenAnswer(invocation -> { Thread.sleep(5000); return ""; });
        var service = new PreviewDemoService(props, bundle, model, new ProcessPreviewCommandRunner(bundle));
        var original = preview(3);
        assertThat(service.enrich(original, root, root, null).warnings()).anyMatch(w -> w.contains("使用原组件预览"));
        clearInvocations(model);
        props.setEnabled(false);
        assertThat(service.enrich(original, root, root, null)).isSameAs(original);
        verifyNoInteractions(model);
    }

    @Test void checksSizeAndFileCountBeforeWritingAndProtectsExistingFiles(@TempDir Path root) throws Exception {
        prepare(root);
        var bundle = bundle(root);
        var model = model(DEMO);
        // 本用例验证 Java 的数量、大小和文件保护规则，不重复执行 SFC 编译验收。
        PreviewCommandRunner validator = (command, work, stdin, stdout, stderr, timeout) -> {
            Files.writeString(stdout, "{\"valid\":true}");
            return 0;
        };
        var service = new PreviewDemoService(new PreviewDemoProperties(), bundle, model, validator);
        var files = new LinkedHashMap<>(preview(3).files());
        for (int n = 0; n < 37; n++) files.put("src/f" + n + ".js", "");
        var original = new CatalogDtos.ComponentPreview(ENTRY, files, "", List.of());
        assertThat(service.enrich(original, root, root, null).warnings()).anyMatch(w -> w.contains("上限 40"));
        verifyNoInteractions(model);
        files = new LinkedHashMap<>(preview(3).files());
        files.put("large.txt", "x".repeat(4 * 1024 * 1024 - 100));
        original = new CatalogDtos.ComponentPreview(ENTRY, files, "", List.of());
        assertThat(service.enrich(original, root, root, null).warnings()).anyMatch(w -> w.contains("大小上限"));
        assertThat(Files.exists(root.resolve(PreviewDemoService.DIRECTORY))).isFalse();
        String name = "a".repeat(64) + ".vue";
        PreviewDemoService.writeGenerated(root, name, DEMO);
        PreviewDemoService.writeGenerated(root, name, DEMO); // Same content may be reused.
        assertThatThrownBy(() -> PreviewDemoService.writeGenerated(root, name, "different")).isInstanceOf(java.io.IOException.class);
        assertThatThrownBy(() -> PreviewDemoService.writeGenerated(root, "../outside.vue", DEMO)).isInstanceOf(java.io.IOException.class);
        assertThat(Files.readString(root.resolve(PreviewDemoService.DIRECTORY).resolve(name))).isEqualTo(DEMO);
    }

    @Test void invalidJsonAndMissingCompilerFallBackWithoutWriting(@TempDir Path root) throws Exception {
        prepare(root);
        var bundle = bundle(root);
        var model = model(DEMO);
        when(model.generatePreviewDemo(anyString(), anyString(), anyString())).thenReturn("not JSON");
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        PreviewCommandRunner missingCompiler = (command, work, stdin, stdout, stderr, timeout) -> {
            calls.incrementAndGet();
            Files.writeString(stderr, "Cannot find module '@vue/compiler-sfc'");
            return 1;
        };
        var service = new PreviewDemoService(new PreviewDemoProperties(), bundle, model, missingCompiler);
        assertThat(service.enrich(preview(3), root, root, null).files()).isEqualTo(preview(3).files());
        assertThat(calls.get()).isZero();
        when(model.generatePreviewDemo(anyString(), anyString(), anyString())).thenReturn(JSON.writeValueAsString(Map.of("source", DEMO, "description", "demo")));
        bundle.setStyleToolDirectory(root.resolve("no-tools").toString());
        assertThat(service.enrich(preview(3), root, root, null).warnings()).anyMatch(w -> w.contains("compiler-sfc"));
        assertThat(calls.get()).isEqualTo(1);
        assertThat(Files.exists(root.resolve(PreviewDemoService.DIRECTORY))).isFalse();
    }

    @Test void generatesOnceAfterRuntimeRetriesUsingTheFinalRuntime(@TempDir Path root) throws Exception {
        prepare(root);
        var bundle = bundle(root);
        var coordinator = mock(PreviewRuntimeCoordinator.class);
        var demo = mock(PreviewDemoService.class);
        var runner = new ProcessPreviewCommandRunner(bundle);
        var first = new PreviewRuntimeContext("older", "node", "18.20.0", "npm", "npm.cjs", "10.0.0", "test");
        var last = new PreviewRuntimeContext("newer", "node", "22.0.0", "npm", "npm.cjs", "10.0.0", "test");
        when(coordinator.enabled()).thenReturn(true);
        when(coordinator.build(any(), eq(root), any())).thenAnswer(invocation -> {
            PreviewRuntimeCoordinator.Build build = invocation.getArgument(2);
            build.run(root, first);
            return build.run(root, last);
        });
        when(demo.enrich(any(), eq(root), eq(root), eq(last))).thenAnswer(invocation -> invocation.getArgument(0));
        var result = new PreviewVendorBundler(bundle, runner, new PreviewDependencyInstaller(bundle, runner), coordinator, demo)
                .enrich(preview(2), root);
        assertThat(result.entryFile()).isEqualTo(ENTRY);
        verify(demo, times(1)).enrich(any(), eq(root), eq(root), eq(last));
        verifyNoMoreInteractions(demo);
    }

    @Test void doesNotRunWithoutTrustOrOverwriteAReservedDirectoryFile(@TempDir Path root) throws Exception {
        prepare(root);
        var bundle = bundle(root);
        bundle.setTrustedBuildEnvironment(false);
        var model = model(DEMO);
        var service = new PreviewDemoService(new PreviewDemoProperties(), bundle, model, new ProcessPreviewCommandRunner(bundle));
        assertThat(service.enrich(preview(3), root, root, null).warnings()).anyMatch(w -> w.contains("受信任"));
        verifyNoInteractions(model);
        Files.writeString(root.resolve(PreviewDemoService.DIRECTORY), "keep me");
        assertThatThrownBy(() -> PreviewDemoService.writeGenerated(root, "b".repeat(64) + ".vue", DEMO)).isInstanceOf(java.io.IOException.class);
        assertThat(Files.readString(root.resolve(PreviewDemoService.DIRECTORY))).isEqualTo("keep me");
    }
}
