package com.company.componenthub.ai.application;

import com.company.componenthub.component.dto.CatalogDtos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PreviewStyleCompilerTest {
    private static final Path TOOLS = Path.of("config/preview-style-tools").toAbsolutePath();

    private PreviewBundleProperties properties() {
        assumeTrue(Files.isDirectory(TOOLS.resolve("node_modules/sass")), "先在 config/preview-style-tools 安装测试编译器");
        var properties = new PreviewBundleProperties();
        properties.setTrustedBuildEnvironment(true);
        properties.setInstallDependencies(false);
        properties.setStyleToolDirectory(TOOLS.toString());
        properties.setLogDirectory("target/preview-style-test");
        return properties;
    }

    private CatalogDtos.ComponentPreview preview(String source) {
        return new CatalogDtos.ComponentPreview("src/checkList.vue", Map.of("src/checkList.vue", source), "", List.of());
    }

    private void prepare(Path root) throws Exception {
        Files.createDirectories(root.resolve("node_modules"));
        Files.createDirectories(root.resolve("src"));
        Files.writeString(root.resolve("package.json"), "{\"dependencies\":{\"vue\":\"^2.6.14\"}}");
    }

    private CatalogDtos.ComponentPreview compile(CatalogDtos.ComponentPreview preview, Path root, PreviewBundleProperties properties, Map<String, String> aliases) {
        var runner = new ProcessPreviewCommandRunner(properties);
        return new PreviewStyleCompiler(properties, runner, new PreviewDependencyInstaller(properties, runner)).enrich(preview, root, aliases);
    }

    @Test
    void compilesInlineScopedScssAndAliasUseWithoutAnyVendorImports(@TempDir Path root) throws Exception {
        prepare(root);
        Files.createDirectories(root.resolve("src/theme"));
        Files.writeString(root.resolve("src/theme/_tokens.scss"), "$brand: #123456;");
        String source = "<template><div class=\"check-list\">联系人</div></template><script>export default {name: 'CheckList'}</script>"
                + "<style scoped lang=\"scss\">@use '@theme/tokens' as *;.check-list { color:$brand;.row {margin:2px;} }</style>";
        var properties = properties();
        var runner = new ProcessPreviewCommandRunner(properties);
        var result = new PreviewVendorBundler(properties, runner, new PreviewDependencyInstaller(properties, runner))
                .enrich(preview(source), root, Map.of("@theme", "src/theme"));
        assertThat(result.warnings()).isEmpty();
        assertThat(result.files().get("src/checkList.vue")).contains("<style scoped>", "color: #123456", ".check-list .row", "export default {name: 'CheckList'}")
                .doesNotContain("lang=", "$brand");
        try (var paths = Files.walk(Path.of(properties.getLogDirectory()))) {
            assertThat(paths.anyMatch(file -> file.getFileName().toString().equals("styles.log"))).isTrue();
        }
    }

    @Test
    void compilesStandaloneScssSassAndExternalLessWithImports(@TempDir Path root) throws Exception {
        prepare(root);
        Files.writeString(root.resolve("src/tokens.less"), "@brand: #223344;");
        Files.writeString(root.resolve("src/theme.less"), "@import './tokens.less'; .check-list {color:@brand;}");
        var original = new CatalogDtos.ComponentPreview("src/checkList.vue", Map.of(
                "src/checkList.vue", "<template><div/></template><style scoped src=\"./theme.less\" lang=\"less\" />",
                "src/theme.scss", "$gap:2px;.root{.child{padding:$gap;}}",
                "src/theme.sass", "$gap: 3px\n.root\n  padding: $gap"), "", List.of());
        var result = compile(original, root, properties(), Map.of());
        assertThat(result.warnings()).isEmpty();
        assertThat(result.files().get("src/checkList.vue")).contains("color: #223344", "<style scoped ", "</style>").doesNotContain("src=", "lang=");
        assertThat(result.files().get("src/theme.scss")).startsWith("/* component-hub:compiled-css */").contains(".root .child", "padding: 2px");
        assertThat(result.files().get("src/theme.sass")).contains("padding: 3px");
    }

    @Test
    void appliesExplicitGlobalAdditionalDataWithoutExecutingRepositoryConfig(@TempDir Path root) throws Exception {
        prepare(root);
        Files.writeString(root.resolve("src/_globals.scss"), "$brand: #abcdef;");
        var properties = properties();
        properties.setStyleAdditionalData(Map.of("scss", "@use '@/globals' as *;"));
        var result = compile(preview("<template><div/></template><style lang='scss'>.box{color:$brand;}</style>"), root, properties, Map.of());
        assertThat(result.warnings()).isEmpty();
        assertThat(result.files().get("src/checkList.vue")).contains("color: #abcdef");
    }

    @Test
    void reportsUndefinedVariablesAndMissingFilesWithoutDiscardingTheComponent(@TempDir Path root) throws Exception {
        prepare(root);
        var original = preview("<template><div>仍可预览</div></template><style lang=\"scss\">.box{color:$missing;}</style><style src=\"./absent.less\" lang=\"less\"></style>");
        var result = compile(original, root, properties(), Map.of());
        assertThat(result.files()).isEqualTo(original.files());
        assertThat(result.warnings()).anyMatch(item -> item.contains("Undefined variable") && item.contains("style[0]"));
        assertThat(result.warnings()).anyMatch(item -> item.contains("没有找到关联样式") && item.contains("absent.less"));
    }

    @Test
    void rejectsReadsOutsideRepositoryAndLessExecutablePlugins(@TempDir Path directory) throws Exception {
        Path root = Files.createDirectories(directory.resolve("repository"));
        prepare(root);
        Files.writeString(directory.resolve("_secret.scss"), "$secret:red;");
        var original = preview("<template><div/></template><style lang='scss'>@use '../../secret';</style><style lang='less'>@plugin 'malicious';</style>");
        var result = compile(original, root, properties(), Map.of());
        assertThat(result.warnings()).anyMatch(item -> item.contains("越出仓库"));
        assertThat(result.warnings()).anyMatch(item -> item.contains("禁止 Less @plugin"));
        assertThat(result.files()).isEqualTo(original.files());
    }

    @Test
    void compilesPackageSassPartialsAndScopedPackageImports(@TempDir Path root) throws Exception {
        prepare(root);
        Path corporate = Files.createDirectories(root.resolve("node_modules/@corp/theme"));
        Files.writeString(corporate.resolve("_tokens.scss"), "$brand: red;");
        var result = compile(preview("<template><div/></template><style lang='scss'>@use '~@corp/theme/tokens' as *;.box{color:$brand;}</style>"), root, properties(), Map.of());
        assertThat(result.warnings()).isEmpty();
        assertThat(result.files().get("src/checkList.vue")).contains("color: red");
    }

    @Test
    void doesNotExecuteStylesWithoutTrustedEnvironment(@TempDir Path root) {
        var properties = new PreviewBundleProperties();
        PreviewCommandRunner runner = (command, work, stdin, stdout, stderr, timeout) -> { throw new AssertionError("Should not execute"); };
        var original = preview("<template><div/></template><style lang='scss'>.box{color:red;}</style>");
        var result = new PreviewStyleCompiler(properties, runner, new PreviewDependencyInstaller(properties, runner)).enrich(original, root, Map.of());
        assertThat(result.files()).isEqualTo(original.files());
        assertThat(result.warnings()).anyMatch(item -> item.contains("隔离构建环境"));
    }
}
