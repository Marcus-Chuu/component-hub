package com.company.componenthub.ai.application;

import com.company.componenthub.component.dto.CatalogDtos;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PreviewRuntimeDetectorTest {
    private CatalogDtos.ComponentPreview preview(String entry) {
        return new CatalogDtos.ComponentPreview(entry, Map.of(entry, "<template><div/></template>"), "", List.of());
    }

    private int major(CatalogDtos.ComponentPreview preview) throws Exception {
        return new ObjectMapper().readTree(preview.files().get(PreviewRuntimeDetector.FILE)).path("vueMajor").asInt();
    }

    @Test
    void detectsVue2EvenWithoutVendorImportsOrEnabledBundling(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("package.json"), "{\"dependencies\":{\"vue\":\"^2.6.14\"}}");
        var properties = new PreviewBundleProperties();
        properties.setEnabled(false);
        PreviewCommandRunner runner = (command, work, stdin, stdout, stderr, timeout) -> { throw new AssertionError("No install expected"); };
        var bundler = new PreviewVendorBundler(properties, runner, new PreviewDependencyInstaller(properties, runner));
        assertThat(major(bundler.enrich(preview("src/Widget.vue"), root))).isEqualTo(2);
    }

    @Test
    void owningPackageWinsInMixedVueWorkspace(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("package.json"), "{\"workspaces\":[\"packages/*\"],\"dependencies\":{\"vue\":\"^3.5.0\"}}");
        Path child = Files.createDirectories(root.resolve("packages/legacy"));
        Files.writeString(child.resolve("package.json"), "{\"peerDependencies\":{\"vue\":\"~2.7.16\"}}");
        assertThat(major(PreviewRuntimeDetector.enrich(preview("packages/legacy/src/Widget.vue"), root))).isEqualTo(2);
        Files.writeString(child.resolve("package.json"), "{}");
        assertThat(major(PreviewRuntimeDetector.enrich(preview("packages/legacy/src/Widget.vue"), root))).isEqualTo(3);
    }

    @Test
    void npmAliasWorksAndUnresolvedMixedRangeDoesNotGuess(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("package.json"), "{\"dependencies\":{\"vue\":\"npm:vue@^2.7.16\"}}");
        assertThat(major(PreviewRuntimeDetector.enrich(preview("Widget.vue"), root))).isEqualTo(2);
        Files.writeString(root.resolve("package.json"), "{\"peerDependencies\":{\"vue\":\"^2 || ^3\"}}");
        var unresolved = PreviewRuntimeDetector.enrich(preview("Widget.vue"), root);
        assertThat(major(unresolved)).isZero();
        assertThat(unresolved.warnings()).anyMatch(item -> item.contains("无法确定"));
        Path installed = Files.createDirectories(root.resolve("node_modules/vue"));
        Files.writeString(installed.resolve("package.json"), "{\"version\":\"2.7.16\"}");
        assertThat(major(PreviewRuntimeDetector.enrich(preview("Widget.vue"), root))).isEqualTo(2);
    }

    @Test
    void acceptsBoundedRangesButRejectsCrossMajorHyphenRange(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("package.json"), "{\"dependencies\":{\"vue\":\">=2.6.0 <3.0.0\"}}");
        assertThat(major(PreviewRuntimeDetector.enrich(preview("Widget.vue"), root))).isEqualTo(2);
        Files.writeString(root.resolve("package.json"), "{\"dependencies\":{\"vue\":\"2.6.0 - 3.5.0\"}}");
        assertThat(major(PreviewRuntimeDetector.enrich(preview("Widget.vue"), root))).isZero();
    }

    @Test
    void resolvesAmbiguousVersionAfterDependencyInstallation(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("package.json"), "{\"dependencies\":{\"vue\":\"^2 || ^3\"}}");
        var before = PreviewRuntimeDetector.enrich(preview("Widget.vue"), root);
        Path installed = Files.createDirectories(root.resolve("node_modules/vue"));
        Files.writeString(installed.resolve("package.json"), "{\"version\":\"2.7.16\"}");
        var after = PreviewRuntimeDetector.enrich(before, root);
        assertThat(major(after)).isEqualTo(2);
        assertThat(after.warnings()).noneMatch(item -> item.contains("无法确定"));
    }

    @Test
    void malformedOrEscapingRepositoryIsNotSilentlyVue3(@TempDir Path root) throws Exception {
        assertThat(major(PreviewRuntimeDetector.enrich(preview("../Widget.vue"), root))).isZero();
        Files.writeString(root.resolve("package.json"), "invalid");
        assertThat(major(PreviewRuntimeDetector.enrich(preview("Widget.vue"), root))).isZero();
    }

    @Test
    void unversionedAndSingleFileBundlesKeepLegacyBehavior(@TempDir Path root) {
        var preview = preview("Widget.vue");
        assertThat(PreviewRuntimeDetector.enrich(preview, root)).isSameAs(preview);
        assertThat(PreviewRuntimeDetector.enrich(preview, null)).isSameAs(preview);
    }
}
