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

/** Real Node + npm + esbuild, with a local file dependency and no registry requests. */
class PreviewManagedRuntimeAcceptanceTest {
    @Test void buildsWithRealInstalledRuntimeAndKeepsOriginalRepositoryClean(@TempDir Path root) throws Exception {
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        Path node = java.util.Arrays.stream(System.getenv("PATH").split(java.util.regex.Pattern.quote(java.io.File.pathSeparator)))
                .map(Path::of).map(directory -> directory.resolve(windows ? "node.exe" : "node"))
                .filter(Files::isRegularFile).findFirst().orElse(null);
        assumeTrue(node != null, "Node is required for the managed runtime acceptance check");
        node = node.toRealPath();
        Path npm = node.getParent().resolve(windows ? "node_modules/npm/bin/npm-cli.js" : "../lib/node_modules/npm/bin/npm-cli.js").normalize();
        Path esbuild = Path.of("../component-hub-web/node_modules/.bin/" + (windows ? "esbuild.cmd" : "esbuild")).toAbsolutePath().normalize();
        assumeTrue(Files.isRegularFile(npm) && Files.isRegularFile(esbuild), "Install local npm and web development dependencies first");
        Path source = Files.createDirectory(root.resolve("source"));
        String manifest = "{\"name\":\"managed-preview\",\"version\":\"1.0.0\",\"dependencies\":{\"fixture-lib\":\"file:./fixture\"}}";
        Files.writeString(source.resolve("package.json"), manifest);
        Path fixture = Files.createDirectory(source.resolve("fixture"));
        Files.writeString(fixture.resolve("package.json"), "{\"name\":\"fixture-lib\",\"version\":\"1.0.0\",\"main\":\"index.js\",\"scripts\":{\"postinstall\":\"node -e \\\"require('fs').writeFileSync('unsafe-script-ran','1')\\\"\"}}");
        Files.writeString(fixture.resolve("index.js"), "exports.title='managed-runtime-real-bundle';");
        Path entry = Files.createDirectories(source.resolve("src")).resolve("Widget.vue");
        Files.writeString(entry, "<script>import {title} from 'fixture-lib'; export default {data(){return {title}}}</script><template><div>{{title}}</div></template>");
        var bundle = new PreviewBundleProperties();
        bundle.setTrustedBuildEnvironment(true);
        bundle.setStrictLockfile(false);
        bundle.setRegistry("http://127.0.0.1:9/");
        bundle.setCacheDirectory(root.resolve("npm-cache").toString());
        bundle.setLogDirectory(root.resolve("logs").toString());
        bundle.setExecutable(esbuild.toString());
        var runtime = new PreviewRuntimeProperties();
        runtime.setEnabled(true);
        runtime.setWorkDirectory(root.resolve("runtime-cache").toString());
        var profile = new PreviewRuntimeProperties.Profile();
        profile.setId("installed-node");
        profile.setNodeExecutable(node.toString());
        profile.setPackageManagers(Map.of("npm", npm.toString()));
        runtime.setProfiles(List.of(profile));
        var runner = new ProcessPreviewCommandRunner(bundle);
        var coordinator = new PreviewRuntimeCoordinator(runtime, bundle, runner, null);
        var bundler = new PreviewVendorBundler(bundle, runner, new PreviewDependencyInstaller(bundle, runner), coordinator);
        var preview = new CatalogDtos.ComponentPreview("src/Widget.vue", Map.of("src/Widget.vue", Files.readString(entry)), "", List.of());
        var result = bundler.enrich(preview, source);
        assertThat(result.warnings()).noneMatch(value -> value.contains("失败") || value.contains("异常") || value.contains("未找到"));
        assertThat(result.files().get(PreviewVendorBundler.vendorKey("fixture-lib"))).contains("managed-runtime-real-bundle");
        assertThat(result.files()).containsKey("__preview_build__.json");
        assertThat(source.resolve("node_modules")).doesNotExist();
        assertThat(source.resolve("package-lock.json")).doesNotExist();
        assertThat(Files.readString(source.resolve("package.json"))).isEqualTo(manifest);
        try (var files = Files.walk(root.resolve("runtime-cache"))) {
            assertThat(files.map(path -> path.getFileName().toString())).doesNotContain("unsafe-script-ran");
        }
        assertThat(bundler.enrich(preview, source).files().get(PreviewVendorBundler.vendorKey("fixture-lib")))
                .isEqualTo(result.files().get(PreviewVendorBundler.vendorKey("fixture-lib")));
    }
}
