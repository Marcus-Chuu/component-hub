package com.company.componenthub.ai.application;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.component.application.ComponentDependencyType;
import com.company.componenthub.component.dto.CatalogDtos.ComponentPreview;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PreviewSandboxTest {
    @TempDir Path root;
    private final CurrentUser user = mock(CurrentUser.class);
    private final AuditService audit = mock(AuditService.class);
    private final PreviewBundleProperties config = new PreviewBundleProperties();

    private PreviewBuildSettings settings() throws Exception {
        var runtime = new PreviewRuntimeProperties();
        runtime.setWorkDirectory(root.resolve("cache").toString());
        config.setInstallTimeout(java.time.Duration.ofSeconds(20));
        config.setLogDirectory(root.resolve("logs").toString());
        config.setCacheDirectory(root.resolve("npm-cache").toString());
        config.setTrustedBuildEnvironment(true);
        config.setStyleToolDirectory(Path.of("config/preview-style-tools").toAbsolutePath().toString());
        config.setStrictLockfile(false);
        return new PreviewBuildSettings(user, audit, config, runtime);
    }

    @Test void adminOnlyAndSavedSettingsSurviveRestart() throws Exception {
        var service = settings();
        var options = new PreviewBuildSettings.Options("https://10.12.34.56/group", true, true, 12, 5);
        when(user.required()).thenReturn(new CurrentUser.UserIdentity(1L, "user", "test", 1L, List.of("MAINTAINER")));
        assertThatThrownBy(service::view).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.save(options)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(service::clearFailures).isInstanceOf(BusinessException.class);
        when(user.required()).thenReturn(new CurrentUser.UserIdentity(2L, "admin", "test", 1L, List.of("ADMIN")));
        for (String url : List.of("https://registry.npmjs.org/", "http://127.0.0.1/", "http://10.0.0.1/?token=pass",
                "https://user:pass@10.0.0.2/", "file:///example", "https://8.8.8.8")) {
            assertThatThrownBy(() -> service.save(new PreviewBuildSettings.Options(url, true, true, 8, 5)))
                    .isInstanceOf(BusinessException.class);
        }
        service.save(options);
        var restored = settings();
        assertThat(restored.view().options().registry()).isEqualTo(options.registry() + "/");
        assertThat(restored.current().config().getMaxSpecifiers()).isEqualTo(12);
        assertThat(restored.current().config().isTrustedBuildEnvironment()).isTrue();
        assertThat(restored.current().config().isStrictLockfile()).isFalse();
    }

    @Test void failedInstallsExpireOnConfigurationChangeAndManualRetry() throws Exception {
        var attempts = new AtomicInteger();
        var repo = Files.createDirectory(root.resolve("repo"));
        Files.writeString(repo.resolve("package.json"), "{}");
        config.setInstallTimeout(java.time.Duration.ofSeconds(20));
        config.setLogDirectory(root.resolve("logs").toString());
        config.setTrustedBuildEnvironment(true);
        var installer = new PreviewDependencyInstaller(config, (cmd, cwd, in, out, err, timeout) -> {
            attempts.incrementAndGet();
            Files.writeString(err, "mock registry unavailable");
            return 1;
        }, 3);
        assertThat(installer.ensure(repo)).isNotEmpty();
        assertThat(installer.ensure(repo)).isNotEmpty();
        assertThat(attempts.get()).isOne();
        Files.writeString(repo.resolve("package.json"), "{\"name\":\"changed\"}");
        installer.ensure(repo);
        installer.clearFailures();
        installer.ensure(repo);
        assertThat(attempts.get()).isEqualTo(3);
    }

    /** 纯 Maven 交付不包含 node_modules，实际编译用例仅在本地工具链就绪时运行。 */
    private static void requirePreviewTools() {
        var modules = Path.of("config/preview-style-tools/node_modules");
        for (var name : List.of("sass", "less", "@vue/compiler-sfc", "esbuild")) {
            org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(modules.resolve(name).resolve("package.json")),
                    "请先在 config/preview-style-tools 安装 " + name);
        }
    }

    @ParameterizedTest @ValueSource(strings = {"2.6.14","3.5.0"})
    void compilesVueStylesInsideIsolatedCopyAndSkipsUnrelatedDevTools(String version) throws Exception {
        requirePreviewTools();
        Path repo = Files.createDirectory(root.resolve("vue"));
        Path src = Files.createDirectory(repo.resolve("src"));
        String manifest = """
                {"name":"sample","dependencies":{"vue":"file:./vue-lib","corp-ui":"file:./corp-ui"},
                "devDependencies":{"old-tool":"https://retired.invalid/tool.tgz"}}
                """;
        Files.writeString(repo.resolve("package.json"), manifest);
        Files.writeString(repo.resolve(".npmrc"), "registry=https://retired.invalid/\n");
        Files.writeString(repo.resolve("package-lock.json"), "{}");
        Files.writeString(repo.resolve("yarn.lock"), "# yarn lockfile v1\n");
        Path unrelated = Files.createDirectory(repo.resolve("unrelated"));
        Files.writeString(unrelated.resolve("package.json"), "{\"dependencies\":{\"unused\":\"https://retired.invalid/tool.tgz\"}}");
        Path vue = Files.createDirectories(repo.resolve("vue-lib"));
        Files.writeString(vue.resolve("package.json"), "{\"name\":\"vue\",\"version\":\"" + version + "\"}");
        Path corp = Files.createDirectory(repo.resolve("corp-ui"));
        Files.writeString(corp.resolve("package.json"), "{\"name\":\"corp-ui\",\"version\":\"1.0.0\",\"devDependencies\":{\"unused\":\"https://retired.invalid/tool.tgz\"}}");
        Files.writeString(corp.resolve("index.js"), "import './theme.css'; export const Card = {}");
        Files.writeString(corp.resolve("theme.css"), ".corporate{color:blue}");
        String code = "<template><div class='box'>Demo</div></template><script>import {Card} from 'corp-ui'; export default {}</script>"
                + "<style scoped lang='scss'>$n:8px;.box{padding:$n;}</style>";
        Files.writeString(src.resolve("Demo.vue"), code);
        config.setRegistry("http://127.0.0.1:9/");
        var service = settings();
        var source = new ComponentPreview("src/Demo.vue", Map.of("src/Demo.vue", code), "", List.of());
        var result = new PreviewSandbox(service).build(source, repo, Map.of(), null, null);
        assertThat(result.warnings()).allMatch(note -> note.contains("非冻结"));
        assertThat(result.files().get("src/Demo.vue")).contains("8px").doesNotContain("$n");
        assertThat(result.files().get("__preview_vendor__/corp-ui.mjs")).contains(".corporate");
        assertThat(result.files().get("__preview_runtime__.json")).contains("\"vueMajor\":" + version.charAt(0));
        assertThat(repo.resolve("node_modules")).doesNotExist();
        assertThat(Files.readString(repo.resolve("package.json"))).isEqualTo(manifest);
        assertThat(Files.readString(corp.resolve("package.json"))).contains("retired.invalid");
        assertThat(Files.readString(repo.resolve(".npmrc"))).contains("retired.invalid");
        assertThat(Files.readString(repo.resolve("yarn.lock"))).contains("lockfile v1");
        assertThat(Files.readString(repo.resolve("package-lock.json"))).isEqualTo("{}");
    }

    @ParameterizedTest @ValueSource(strings = {"tsx","jsx"})
    void compilesReactWithRealLocalPackagesWhenProvided(String extension) throws Exception {
        requirePreviewTools();
        // 可在离线测试目录放入本地 React、ReactDOM、scheduler 等实际包，无需连接外网。
        Path modules = Path.of(System.getProperty("preview.react.modules", "../test-data/tmp/react-check-view/node_modules"));
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isRegularFile(modules.resolve("react-dom/package.json")));
        Path repo = Files.createDirectory(root.resolve("react"));
        Path src = Files.createDirectory(repo.resolve("src"));
        StringBuilder deps = new StringBuilder();
        for (String name : List.of("react", "react-dom", "scheduler", "loose-envify", "js-tokens")) {
            Path source = modules.resolve(name);
            if (!Files.isDirectory(source)) continue;
            try (var stream = Files.walk(source)) {
                for (Path item : stream.toList()) {
                    Path target = repo.resolve("pkgs").resolve(name).resolve(source.relativize(item));
                    if (Files.isDirectory(item)) Files.createDirectories(target);
                    else Files.copy(item, target);
                }
            }
            // file: 链接会让 npm 尝试获取库自己的测试工具。测试只使用实际运行时代码，依赖统一由根清单列出。
            var json = new com.fasterxml.jackson.databind.ObjectMapper();
            var file = repo.resolve("pkgs").resolve(name).resolve("package.json").toFile();
            var pkg = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(file);
            pkg.remove(List.of("devDependencies", "dependencies", "optionalDependencies", "peerDependencies"));
            json.writeValue(file, pkg);
            if (!deps.isEmpty()) deps.append(',');
            deps.append("\"").append(name).append("\":\"file:./pkgs/").append(name).append("\"");
        }
        Files.writeString(repo.resolve("package.json"), "{\"name\":\"local-check\",\"dependencies\":{" + deps + "}}");
        Files.writeString(src.resolve("style.module.scss"), "$color:#123456;.blue {color:$color;}");
        Files.writeString(src.resolve("theme.less"), "@space:8px;.demo{padding:@space;}");
        String code = "import styles from './style.module.scss';import './theme.less';"
                + "export default function Demo(){return <button className={styles.blue}>Demo</button>}";
        String entry = "src/Demo." + extension;
        Files.writeString(repo.resolve(entry), code);
        var input = new ComponentPreview(entry, Map.of(entry, code), "", List.of());
        config.setRegistry("http://127.0.0.1:9/");
        var settings = settings();
        when(user.required()).thenReturn(new CurrentUser.UserIdentity(2L, "admin", "test", 1L, List.of("ADMIN")));
        settings.save(new PreviewBuildSettings.Options(config.getRegistry(), false, true, 8, 3));
        var result = new PreviewSandbox(settings).build(input, repo, Map.of(), null, null);
        assertThat(result.warnings()).isEmpty();
        assertThat(result.files().get("__preview_react__.js")).contains("ComponentHubReact");
        assertThat(result.files().get("__preview_react__.css")).contains("#123456", "8px");
        assertThat(repo.resolve("node_modules")).doesNotExist();
    }

    @Test void includesStyleOnlyPackagesAndRejectsLocalEscapes() throws Exception {
        var source = new ComponentPreview("Theme.vue", Map.of("Theme.vue", "<style src='~@bank/ui/theme.css'/>"), "", List.of());
        assertThat(PreviewSandbox.dependencies(source, Map.of())).containsExactly("@bank/ui");
        Path repo = Files.createDirectory(root.resolve("repo"));
        Files.writeString(repo.resolve("package.json"), "{\"dependencies\":{\"@bank/ui\":\"file:../outside\"}}");
        config.setRegistry("http://127.0.0.1:9/");
        var sandbox = new PreviewSandbox(settings());
        for (int i = 0; i < 2; i++) {
            var failed = sandbox.build(source, repo, Map.of(), null, null);
            assertThat(failed.warnings()).anyMatch(note -> note.contains("本地依赖指向预览副本外部"));
        }
        assertThat(repo.resolve("node_modules")).doesNotExist();
    }

    @Test void normalizesLegacyAndGeneratedDependenciesButRejectsInvalidManualInput() {
        assertThat(ComponentDependencyType.normalize("npm", false)).isEqualTo("RUNTIME");
        assertThat(ComponentDependencyType.normalize("peer-dependencies", true)).isEqualTo("PEER");
        assertThat(ComponentDependencyType.normalize("Sass", true)).isEqualTo("STYLE");
        assertThat(ComponentDependencyType.normalize("old-model-type", true)).isEqualTo("RUNTIME");
        assertThatThrownBy(() -> ComponentDependencyType.normalize("old-model-type", false)).isInstanceOf(BusinessException.class);
    }

    @Test void sharesOneImmutableSourceAcrossEntriesAndReusesTheInstallTreeOnNextScan() throws Exception {
        var service = settings();
        var sandbox = new PreviewSandbox(service);
        Path repo = Files.createDirectory(root.resolve("project"));
        Files.writeString(repo.resolve("package.json"), "{\"dependencies\":{\"vue\":\"2.7.16\"}}");
        String code = "<template><div>ok</div></template>";
        for (String path : List.of("A.vue", "B.vue")) Files.writeString(repo.resolve(path), code);
        Path captured;
        try (var snapshot = sandbox.captureForScan(repo)) {
            captured = snapshot.snapshot();
            Files.writeString(repo.resolve("A.vue"), "modified after capture");
            for (String path : List.of("A.vue", "B.vue")) {
                var input = new ComponentPreview(path, Map.of(path, code), "", List.of());
                var built = sandbox.build(input, captured, Map.of(), null, null, snapshot);
                assertThat(built.warnings()).isEmpty();
                assertThat(built.files().get("__preview_runtime__.json")).contains("\"vueMajor\":2");
            }
            assertThat(Files.readString(captured.resolve("A.vue"))).isEqualTo(code);
        }
        assertThat(captured).doesNotExist();
        Files.writeString(repo.resolve("A.vue"), code);
        try (var snapshot = sandbox.captureForScan(repo)) {
            var input = new ComponentPreview("A.vue", Map.of("A.vue", code), "", List.of());
            sandbox.build(input, snapshot.snapshot(), Map.of(), null, null, snapshot);
        }
        try (var entries = Files.list(service.directory().resolve("builds"))) {
            assertThat(entries.filter(path -> Files.exists(path.resolve("repository"))).count()).isOne();
        }
    }
}
