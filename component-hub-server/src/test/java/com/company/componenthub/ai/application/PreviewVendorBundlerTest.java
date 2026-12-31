package com.company.componenthub.ai.application;

import com.company.componenthub.component.dto.CatalogDtos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PreviewVendorBundlerTest {
    /**
     * description : 构造预览包
     *
     * @param files 源码包
     * @return 预览包
     */
    private static CatalogDtos.ComponentPreview preview(Map<String, String> files) {
        return new CatalogDtos.ComponentPreview("src/Widget.vue",
                new LinkedHashMap<>(files), "内容", List.of());
    }

    /**
     * description : 构造带 node_modules 的仓库目录
     *
     * @param root 仓库目录
     * @param shim 打包器入口相对路径
     * @throws IOException 写入失败
     */
    private static void prepareRepository(Path root, String shim) throws IOException {
        Files.createDirectories(root.resolve("node_modules/.bin"));
        Path executable = root.resolve(shim);
        Files.writeString(executable, "stub", StandardCharsets.UTF_8);
    }

    /**
     * description : 打包器入口相对路径
     *
     * @return 相对路径
     */
    private static String shimName() {
        return System.getProperty("os.name", "").toLowerCase().contains("win")
                ? "node_modules/.bin/esbuild.cmd" : "node_modules/.bin/esbuild";
    }

    /**
     * description : 构造配置
     *
     * @return 配置
     */
    private static PreviewBundleProperties properties() {
        PreviewBundleProperties properties = new PreviewBundleProperties();
        properties.setTrustedBuildEnvironment(true);
        properties.setInstallDependencies(false);
        properties.setTimeout(Duration.ofSeconds(30));
        properties.setLogDirectory("target/preview-build-test");
        return properties;
    }

    /**
     * description : 构造打包器
     *
     * @param properties 配置
     * @param runner 命令执行器
     * @return 打包器
     */
    private static PreviewVendorBundler bundler(PreviewBundleProperties properties, PreviewCommandRunner runner) {
        return new PreviewVendorBundler(properties, runner, new PreviewDependencyInstaller(properties, runner));
    }

    /**
     * description : 从命令里取出产物路径并写出打包结果
     *
     * @param command 打包命令
     * @param content 产物内容
     * @throws IOException 写入失败
     */
    private static void writeBundle(List<String> command, String content) throws IOException {
        Path output = Path.of(command.stream().filter(item -> item.startsWith("--outfile=")).findFirst()
                .orElseThrow().substring("--outfile=".length()));
        Files.writeString(output, content, StandardCharsets.UTF_8);
    }

    @Test
    void buildsVendorKeyTheRuntimeLooksUp() {
        assertThat(PreviewVendorBundler.vendorKey("lodash-es")).isEqualTo("__preview_vendor__/lodash-es.mjs");
        assertThat(PreviewVendorBundler.vendorKey("@company/ui")).isEqualTo("__preview_vendor__/~acompany~sui.mjs");
        assertThat(PreviewVendorBundler.vendorKey("lodash-es/debounce")).isEqualTo("__preview_vendor__/lodash-es~sdebounce.mjs");
        assertThat(PreviewVendorBundler.vendorKey("weird~name")).isEqualTo("__preview_vendor__/weird~~name.mjs");
    }

    @Test
    void preservesNamespaceAlongsideDefaultForCommonJsNamedImports() {
        assertThat(PreviewVendorBundler.bundleSource("mand-mobile"))
                .contains("export * from 'mand-mobile'", "export const __componentHubPreviewExports = __previewModule",
                        "__previewModule.default !== undefined");
    }

    @Test
    void sharesFailedInstallBetweenStylesAndJsButRetriesInANewParse(@TempDir Path root) throws IOException {
        Files.writeString(root.resolve("package.json"), "{\"name\":\"legacy\",\"packageManager\":\"yarn@1.22.19\"}");
        Files.writeString(root.resolve("yarn.lock"), "# yarn lockfile v1\n");
        var properties = properties();
        properties.setInstallDependencies(true);
        var calls = new ArrayList<List<String>>();
        var bundler = bundler(properties, (command, work, stdin, stdout, stderr, timeout) -> {
            calls.add(command);
            Files.writeString(stderr, "warning node-sass@4.14.1: deprecated\n".repeat(100)
                    + "error Your lockfile needs to be updated, but yarn was run with --frozen-lockfile.\n");
            return 1;
        });
        var source = preview(Map.of("src/Widget.vue", "<template><div/></template><script>import axios from 'axios';import mobile from 'mand-mobile';export default {}</script><style lang='scss'>.box{color:red;}</style>"));
        var result = bundler.enrich(source, root);
        assertThat(calls).hasSize(1);
        assertThat(calls.getFirst()).contains("--frozen-lockfile", "--ignore-scripts");
        assertThat(result.warnings().stream().filter(note -> note.startsWith("仓库依赖安装失败："))).hasSize(1);
        assertThat(result.warnings()).anyMatch(note -> note.contains("Your lockfile needs to be updated") && note.contains("锁文件"));
        assertThat(result.warnings()).noneMatch(note -> note.contains("node-sass"));
        assertThat(root.resolve("node_modules/.component-hub-install")).doesNotExist();
        bundler.enrich(source, root);
        assertThat(calls).hasSize(2);
    }

    @Test
    void collectsOnlyRuntimeEnterpriseDependencies() {
        LinkedHashMap<String, String> sources = new LinkedHashMap<>();
        sources.put("src/Widget.vue", """
                <script setup>
                import type { Ref } from 'types-only'
                import { debounce } from 'lodash-es'
                import { createPinia } from 'pinia'
                import { computed } from 'vue'
                import 'element-plus/dist/index.css'
                import './index.scss'
                </script>
                """);
        sources.put("src/use.ts", "import { helper } from '@company/utils';\n");

        // 预览包的 Map 顺序不保证，打包顺序按名称排序，保证多次解析结果一致
        assertThat(PreviewVendorBundler.collectSpecifiers(preview(sources)))
                .containsExactly("@company/utils", "lodash-es", "pinia");
    }

    @Test
    void warnsWhenDependenciesAreMissingAndAutoInstallIsOff(@TempDir Path root) {
        PreviewBundleProperties properties = properties();
        properties.setInstallDependencies(false);

        var result = bundler(properties, (command, work, stdin, stdout, stderr, timeout) -> 0)
                .enrich(preview(Map.of("src/Widget.vue", "<script>import x from 'lodash-es'</script>")), root);

        assertThat(result.files()).hasSize(1);
        assertThat(result.warnings()).anyMatch(item -> item.contains("已关闭自动安装"));
    }

    @Test
    void reportsInstallFailureAndKeepsStubs(@TempDir Path root) throws IOException {
        Files.writeString(root.resolve("package.json"), "{\"name\":\"demo\"}", StandardCharsets.UTF_8);
        PreviewBundleProperties properties = properties();
        properties.setInstallDependencies(true);

        var result = bundler(properties, (command, work, stdin, stdout, stderr, timeout) -> {
            Files.writeString(stderr, "npm ERR! network timeout", StandardCharsets.UTF_8);
            return 1;
        }).enrich(preview(Map.of("src/Widget.vue", "<script>import x from 'lodash-es'</script>")), root);

        assertThat(result.files()).hasSize(1);
        assertThat(result.warnings()).anyMatch(item -> item.contains("仓库依赖安装失败") && item.contains("network timeout"));
    }

    @Test
    void reportsMissingBundlerExecutable(@TempDir Path root) throws IOException {
        Files.createDirectories(root.resolve("node_modules"));

        var result = bundler(properties(), (command, work, stdin, stdout, stderr, timeout) -> 0)
                .enrich(preview(Map.of("src/Widget.vue", "<script>import x from 'lodash-es'</script>")), root);

        assertThat(result.files()).hasSize(1);
        assertThat(result.warnings()).anyMatch(item -> item.contains("未找到预览打包器"));
    }

    @Test
    void mergesBundleOutputIntoThePreviewPackage(@TempDir Path root) throws IOException {
        prepareRepository(root, shimName());
        List<List<String>> invocations = new ArrayList<>();
        PreviewCommandRunner runner = (command, work, stdin, stdout, stderr, timeout) -> {
            invocations.add(command);
            Files.writeString(stdout, "", StandardCharsets.UTF_8);
            Files.writeString(stderr, "", StandardCharsets.UTF_8);
            writeBundle(command, "export const debounce = (value) => value\n");
            return 0;
        };

        var result = bundler(properties(), runner).enrich(
                preview(Map.of("src/Widget.vue", "<script>import { debounce } from 'lodash-es'</script>")), root);

        assertThat(result.files()).containsKey("__preview_vendor__/lodash-es.mjs");
        assertThat(result.files().get("__preview_vendor__/lodash-es.mjs")).contains("export const debounce");
        assertThat(result.files()).containsKey("src/Widget.vue");
        assertThat(result.warnings()).isEmpty();

        List<String> command = invocations.getFirst();
        assertThat(command).contains("--bundle", "--format=esm", "--platform=browser", "--minify");
        assertThat(command).contains("--external:vue", "--external:element-plus");
        assertThat(String.join(" ", command)).contains("--sourcefile=lodash-es");
    }

    @Test
    void fallsBackToStubWhenBundlingFailsOrExceedsLimits(@TempDir Path root) throws IOException {
        prepareRepository(root, shimName());
        PreviewCommandRunner failing = (command, work, stdin, stdout, stderr, timeout) -> {
            Files.writeString(stderr, "Could not resolve \"broken-pkg\"", StandardCharsets.UTF_8);
            return 1;
        };

        var failed = bundler(properties(), failing).enrich(
                preview(Map.of("src/Widget.vue", "<script>import x from 'broken-pkg'</script>")), root);
        assertThat(failed.files()).hasSize(1);
        assertThat(failed.warnings()).anyMatch(item -> item.contains("broken-pkg") && item.contains("打包失败"));

        PreviewCommandRunner oversized = (command, work, stdin, stdout, stderr, timeout) -> {
            writeBundle(command, "x".repeat(800 * 1024));
            return 0;
        };
        PreviewBundleProperties properties = properties();
        properties.setMaxSpecifierBytes(100 * 1024);
        var tooBig = bundler(properties, oversized).enrich(
                preview(Map.of("src/Widget.vue", "<script>import x from 'huge-pkg'</script>")), root);
        assertThat(tooBig.files()).hasSize(1);
        assertThat(tooBig.warnings()).anyMatch(item -> item.contains("huge-pkg") && item.contains("超过单个依赖上限"));
    }

    @Test
    void bundlesVue2DialogWithDualLocksScssAndManySubpathsOffline(@TempDir Path root) throws IOException {
        Path tools = Path.of("config/preview-style-tools").toAbsolutePath().normalize();
        assumeTrue(Files.isDirectory(tools.resolve("node_modules/sass")) && Files.isRegularFile(tools.resolve(shimName())));
        var config = properties();
        config.setStyleToolDirectory(tools.toString());
        config.setInstallDependencies(true);
        config.setStrictLockfile(false);
        config.setMaxSpecifiers(2);
        config.setCacheDirectory(root.resolve("npm-cache").toString());
        Files.writeString(root.resolve("package.json"), """
                {"name":"dialog-preview","version":"1.0.0","dependencies":{
                "vue":"file:./packages/vue","cmtter":"file:./packages/cmtter","moment":"file:./packages/moment"}}
                """);
        Files.writeString(root.resolve(".npmrc"), "offline=true\ninstall-links=true\n");
        Files.writeString(root.resolve("yarn.lock"), "# yarn lockfile v1\n");
        Files.writeString(root.resolve("package-lock.json"), "{}");
        for (String name : List.of("vue", "cmtter", "moment")) {
            Path pkg = Files.createDirectories(root.resolve("packages").resolve(name));
            Files.writeString(pkg.resolve("package.json"), "{\"name\":\"" + name + "\",\"version\":\"2.6.14\"}");
            Files.writeString(pkg.resolve("index.js"), "export default 'local-" + name + "'");
        }
        StringBuilder source = new StringBuilder("<template><div>Dialog</div></template><script>\n"
                + "import { ref } from '@vue/composition-api'\nimport moment from 'moment'\nimport ui from 'cmtter'\n");
        Path utils = Files.createDirectories(root.resolve("packages/cmtter/utils"));
        for (int i = 0; i < 12; i++) {
            Files.writeString(utils.resolve("entry" + i + ".js"),
                    "import { ref } from '@vue/composition-api'; export const value = ref(" + i + ");");
            source.append("import helper").append(i).append(" from 'cmtter/utils/entry").append(i).append("'\n");
        }
        source.append("export default {}</script><style lang=\"scss\">$brand: #123456;.dialog{color:$brand}</style>");
        Files.createDirectories(root.resolve("src"));
        Files.writeString(root.resolve("src/Widget.vue"), source);
        var result = bundler(config, new ProcessPreviewCommandRunner(config)).enrich(
                preview(Map.of("src/Widget.vue", source.toString())), root);
        assertThat(result.warnings()).allMatch(note -> note.contains("非冻结"));
        assertThat(result.files().get("src/Widget.vue")).doesNotContain("$brand").contains("#123456");
        assertThat(result.files()).containsKeys(PreviewVendorBundler.vendorKey("cmtter"), PreviewVendorBundler.vendorKey("moment"))
                .doesNotContainKey(PreviewVendorBundler.vendorKey("@vue/composition-api"));
        assertThat(result.files().keySet().stream().filter(key -> key.startsWith("__preview_vendor__/"))).hasSize(2);
        assertThat(result.files().get(PreviewVendorBundler.vendorKey("cmtter")))
                .contains("@vue/composition-api", "__componentHubPreviewEntries", "cmtter/utils/entry11");
        assertThat(Files.readString(root.resolve("yarn.lock"))).isEqualTo("# yarn lockfile v1\n");
        assertThat(Files.readString(root.resolve("package-lock.json"))).isEqualTo("{}");
    }

    @Test
    void doesNotSubstituteCompositionApiInVue3(@TempDir Path root) throws IOException {
        prepareRepository(root, shimName());
        Files.writeString(root.resolve("package.json"), "{\"dependencies\":{\"vue\":\"^3.5.1\"}}");
        var result = bundler(properties(), (command, work, stdin, stdout, stderr, timeout) -> {
            assertThat(command).doesNotContain("--external:@vue/composition-api");
            writeBundle(command, "export const ref = 1");
            return 0;
        }).enrich(preview(Map.of("src/Widget.vue", "<script>import { ref } from '@vue/composition-api'</script>")), root);
        assertThat(result.files()).containsKey(PreviewVendorBundler.vendorKey("@vue/composition-api"));
    }

    @Test
    void stopsAtConfiguredSpecifierCount(@TempDir Path root) throws IOException {
        prepareRepository(root, shimName());
        PreviewCommandRunner runner = (command, work, stdin, stdout, stderr, timeout) -> {
            writeBundle(command, "export default 1\n");
            return 0;
        };
        PreviewBundleProperties properties = properties();
        properties.setMaxSpecifiers(1);
        var result = bundler(properties, runner).enrich(preview(Map.of(
                "src/Widget.vue", "<script>import a from 'pkg-a'; import b from 'pkg-b'</script>")), root);

        assertThat(result.files().keySet().stream().filter(key -> key.startsWith("__preview_vendor__"))).hasSize(1);
        assertThat(result.warnings()).anyMatch(item -> item.contains("最多打包 1 个第三方依赖") && item.contains("pkg-b"));
    }

    @Test
    void countsFailedAttemptsAgainstTheSpecifierLimit(@TempDir Path root) throws IOException {
        prepareRepository(root, shimName());
        List<String> attemptedSpecifiers = new ArrayList<>();
        PreviewCommandRunner runner = (command, work, stdin, stdout, stderr, timeout) -> {
            attemptedSpecifiers.add(command.stream()
                    .filter(item -> item.startsWith("--sourcefile="))
                    .findFirst().orElseThrow().substring("--sourcefile=".length()));
            return 1;
        };
        PreviewBundleProperties properties = properties();
        properties.setMaxSpecifiers(1);

        var result = bundler(properties, runner).enrich(preview(Map.of(
                "src/Widget.vue", "<script>import a from 'pkg-a'; import b from 'pkg-b'</script>")), root);

        assertThat(attemptedSpecifiers).containsExactly("pkg-a");
        assertThat(result.warnings()).anyMatch(item -> item.contains("pkg-a") && item.contains("打包失败"));
        assertThat(result.warnings()).anyMatch(item -> item.contains("最多打包 1 个第三方依赖") && item.contains("pkg-b"));
    }

    @Test
    void rewritesSandboxWarningsAfterBundling(@TempDir Path root) throws IOException {
        prepareRepository(root, shimName());
        PreviewCommandRunner runner = (command, work, stdin, stdout, stderr, timeout) -> {
            writeBundle(command, "export default 1\n");
            return command.stream().anyMatch(item -> item.contains("resolvable")) ? 0 : 1;
        };
        LinkedHashMap<String, String> sources = new LinkedHashMap<>();
        sources.put("src/Widget.vue", "<script>import a from 'resolvable'; import b from 'broken'</script>");
        var assembled = preview(sources);
        var withSandboxWarning = new CatalogDtos.ComponentPreview(assembled.entryFile(), assembled.files(),
                assembled.defaultSlot(), List.of(PreviewAssembler.SANDBOX_WARNING_PREFIX + "broken、resolvable"));

        var result = bundler(properties(), runner).enrich(withSandboxWarning, root);

        assertThat(result.files()).containsKey(PreviewVendorBundler.vendorKey("resolvable"));
        // 提示里只保留确实没打包成功的依赖
        assertThat(result.warnings()).anyMatch(item -> item.startsWith(PreviewAssembler.SANDBOX_WARNING_PREFIX)
                && item.contains("broken") && !item.contains("resolvable"));
    }

    @Test
    void keepsSandboxWarningWhenNothingWasBundled(@TempDir Path root) throws IOException {
        prepareRepository(root, shimName());
        PreviewCommandRunner failing = (command, work, stdin, stdout, stderr, timeout) -> 1;
        var assembled = preview(Map.of("src/Widget.vue", "<script>import b from 'broken'</script>"));
        var withSandboxWarning = new CatalogDtos.ComponentPreview(assembled.entryFile(), assembled.files(),
                assembled.defaultSlot(), List.of(PreviewAssembler.SANDBOX_WARNING_PREFIX + "broken"));

        var result = bundler(properties(), failing).enrich(withSandboxWarning, root);

        assertThat(result.warnings()).anyMatch(item -> item.startsWith(PreviewAssembler.SANDBOX_WARNING_PREFIX));
    }

    @Test
    void doesNothingWhenDisabled(@TempDir Path root) throws IOException {
        prepareRepository(root, shimName());
        PreviewBundleProperties properties = properties();
        properties.setEnabled(false);
        var original = preview(Map.of("src/Widget.vue", "<script>import x from 'lodash-es'</script>"));

        var result = bundler(properties, (command, work, stdin, stdout, stderr, timeout) -> 0).enrich(original, root);

        assertThat(result).isSameAs(original);
    }

    @Test
    void refusesRepositoryCommandsWithoutTrustedBuildEnvironment(@TempDir Path root) throws IOException {
        prepareRepository(root, shimName());
        PreviewBundleProperties properties = properties();
        properties.setTrustedBuildEnvironment(false);
        var original = preview(Map.of("src/Widget.vue", "<script>import x from 'lodash-es'</script>"));

        var result = bundler(properties,
                (command, work, stdin, stdout, stderr, timeout) -> { throw new AssertionError("不应执行仓库命令"); })
                .enrich(original, root);

        assertThat(result.files()).isEqualTo(original.files());
        assertThat(result.warnings()).anyMatch(item -> item.contains("服务端依赖构建未启用"));
    }

    @Test
    void validatesDependencySignatureEvenWhenNodeModulesAlreadyExists(@TempDir Path root) throws IOException {
        prepareRepository(root, shimName());
        Files.writeString(root.resolve("package.json"), "{\"name\":\"demo\"}", StandardCharsets.UTF_8);
        List<List<String>> invocations = new ArrayList<>();
        PreviewCommandRunner runner = (command, work, stdin, stdout, stderr, timeout) -> {
            invocations.add(command);
            if (command.stream().anyMatch(item -> item.equals("ci") || item.equals("install"))) return 0;
            writeBundle(command, "export default 1\n");
            return 0;
        };
        PreviewBundleProperties properties = properties();
        properties.setInstallDependencies(true);
        var bundler = bundler(properties, runner);
        var source = preview(Map.of("src/Widget.vue", "<script>import x from 'lodash-es'</script>"));

        bundler.enrich(source, root);
        bundler.enrich(source, root);

        long installs = invocations.stream()
                .filter(command -> command.stream().anyMatch(item -> item.equals("ci") || item.equals("install")))
                .count();
        assertThat(installs).isEqualTo(1);
        assertThat(invocations).hasSize(3);
    }

    @Test
    void bundlesARealPackageWithTheRepositoryToolchain() throws IOException {
        Path repository = Path.of("..", "component-hub-web").toAbsolutePath().normalize();
        Path executable = repository.resolve(shimName());
        assumeTrue(Files.isRegularFile(executable), "本机没有可用的 esbuild，跳过真实打包校验");
        assumeTrue(Files.isDirectory(repository.resolve("node_modules/pinia")), "本机没有 pinia 依赖，跳过真实打包校验");

        PreviewBundleProperties properties = properties();
        var result = bundler(properties, new ProcessPreviewCommandRunner(properties)).enrich(
                preview(Map.of("src/Widget.vue", "<script>import { defineStore } from 'pinia'</script>")), repository);

        String bundle = result.files().get(PreviewVendorBundler.vendorKey("pinia"));
        assertThat(bundle).isNotNull();
        assertThat(bundle).contains("defineStore");
        assertThat(bundle.length()).isGreaterThan(1024);
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void installsAndBundlesInNestedFrontendDirectory(@TempDir Path root) throws IOException {
        Path frontend = root.resolve("frontend"); Files.createDirectories(frontend);
        Files.writeString(root.resolve("package.json"), "{\"name\":\"unrelated-backend\"}");
        Files.writeString(frontend.resolve("package.json"), "{\"name\":\"frontend\"}");
        var properties = properties(); properties.setInstallDependencies(true);
        List<Path> directories = new ArrayList<>();
        var bundler = bundler(properties, (command, work, stdin, stdout, stderr, timeout) -> {
            directories.add(work);
            if (command.contains("install")) prepareRepository(work, shimName());
            else writeBundle(command, "export default 42");
            return 0;
        });
        var source = new CatalogDtos.ComponentPreview("frontend/src/Widget.vue", Map.of("frontend/src/Widget.vue", "import util from 'corp-utils'"), "", List.of());
        assertThat(bundler.enrich(source, root).files()).containsKey(PreviewVendorBundler.vendorKey("corp-utils"));
        assertThat(directories).containsExactly(frontend.toRealPath(), frontend.toRealPath());
    }

    @Test
    void installsWorkspaceOnceAndResolvesFromOwningPackage(@TempDir Path root) throws IOException {
        Path app = root.resolve("packages/ui"); Files.createDirectories(app);
        Files.writeString(root.resolve("package.json"), "{\"workspaces\":[\"packages/*\"]}");
        Files.writeString(app.resolve("package.json"), "{}");
        var properties = properties(); properties.setInstallDependencies(true);
        List<Path> installs = new ArrayList<>(); List<Path> builds = new ArrayList<>();
        var bundler = bundler(properties, (command, work, stdin, stdout, stderr, timeout) -> {
            if (command.contains("install")) { installs.add(work); prepareRepository(work, shimName()); }
            else { builds.add(work); writeBundle(command, "export default 42"); }
            return 0;
        });
        var source = new CatalogDtos.ComponentPreview("packages/ui/src/Widget.vue", Map.of("packages/ui/src/Widget.vue", "import a from 'corp-a'; import b from 'corp-b'"), "", List.of());
        var result = bundler.enrich(source, root);
        assertThat(result.files()).containsKeys(PreviewVendorBundler.vendorKey("corp-a"), PreviewVendorBundler.vendorKey("corp-b"));
        assertThat(installs).containsExactly(root.toRealPath());
        assertThat(builds).containsExactly(app.toRealPath(), app.toRealPath());
    }

    @Test
    void rejectsAmbiguousVersionsAcrossPackagesRatherThanPickingFirst(@TempDir Path root) throws IOException {
        Files.writeString(root.resolve("package.json"), "{\"workspaces\":[\"packages/*\"]}");
        Files.createDirectories(root.resolve("node_modules"));
        for (String name : List.of("a", "b")) {
            Files.createDirectories(root.resolve("packages/" + name + "/node_modules/corp-utils"));
            Files.writeString(root.resolve("packages/" + name + "/package.json"), "{}");
        }
        var source = new CatalogDtos.ComponentPreview("packages/a/src/Widget.vue", Map.of("packages/a/src/Widget.vue", "import a from 'corp-utils'", "packages/b/src/util.js", "import a from 'corp-utils'"), "", List.of());
        var result = bundler(properties(), (command, work, stdin, stdout, stderr, timeout) -> { throw new AssertionError("不应执行命令"); }).enrich(source, root);
        assertThat(result.warnings()).anyMatch(note -> note.contains("跨 package 的多版本"));
        assertThat(result.files()).doesNotContainKey(PreviewVendorBundler.vendorKey("corp-utils"));
    }

    @Test
    void sharesHoistedWorkspaceDependencyAcrossPackages(@TempDir Path root) throws IOException {
        Files.writeString(root.resolve("package.json"), "{\"workspaces\":[\"packages/*\"]}");
        for (String name : List.of("a", "b")) {
            Files.createDirectories(root.resolve("packages/" + name)); Files.writeString(root.resolve("packages/" + name + "/package.json"), "{}");
        }
        var config = properties(); config.setInstallDependencies(true);
        List<List<String>> calls = new ArrayList<>();
        var tool = bundler(config, (command, work, stdin, stdout, stderr, timeout) -> {
            calls.add(command);
            if (command.contains("install")) {
                prepareRepository(work, shimName()); Files.createDirectories(work.resolve("node_modules/corp-utils"));
            } else writeBundle(command, "export default 42");
            return 0;
        });
        var source = new CatalogDtos.ComponentPreview("packages/a/src/Widget.vue", Map.of("packages/a/src/Widget.vue", "import a from 'corp-utils'", "packages/b/src/util.js", "import a from 'corp-utils'"), "", List.of());
        var result = tool.enrich(source, root);
        assertThat(result.files()).containsKey(PreviewVendorBundler.vendorKey("corp-utils"));
        assertThat(result.warnings()).isEmpty(); assertThat(calls).hasSize(2);
    }

    @Test
    void bundlesRealNestedPackageDependencyWithControlledEsbuild(@TempDir Path root) throws IOException {
        Path executable = Path.of("..", "component-hub-web").toAbsolutePath().normalize().resolve(shimName());
        assumeTrue(Files.isRegularFile(executable), "需要受控 esbuild");
        Path frontend = root.resolve("frontend");
        Path dependency = frontend.resolve("node_modules/corp-utils"); Files.createDirectories(dependency);
        Files.writeString(frontend.resolve("package.json"), "{}");
        Files.writeString(dependency.resolve("package.json"), "{\"name\":\"corp-utils\",\"version\":\"1.0.0\",\"type\":\"module\",\"main\":\"index.js\"}");
        Files.writeString(dependency.resolve("index.js"), "export const greeting = 'real-nested-preview'");
        var properties = properties(); properties.setExecutable(executable.toString());
        var source = new CatalogDtos.ComponentPreview("frontend/src/Widget.vue", Map.of("frontend/src/Widget.vue", "import { greeting } from 'corp-utils'"), "", List.of());
        var result = bundler(properties, new ProcessPreviewCommandRunner(properties)).enrich(source, root);
        assertThat(result.files().get(PreviewVendorBundler.vendorKey("corp-utils"))).contains("real-nested-preview");
        assertThat(result.warnings()).isEmpty();
    }
}
