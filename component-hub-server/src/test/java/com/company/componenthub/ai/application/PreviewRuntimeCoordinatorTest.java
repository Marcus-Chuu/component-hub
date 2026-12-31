package com.company.componenthub.ai.application;

import com.company.componenthub.ai.model.ModelGateway;
import com.company.componenthub.component.dto.CatalogDtos;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PreviewRuntimeCoordinatorTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test void distinguishesResponseStatusFromDigitsInRegistryUrls() {
        assertThat(PreviewRuntimeCoordinator.runtimeSignals("EBADENGINE registry http://npm.local:404/group/")).contains("ENGINE_MISMATCH");
        assertThat(PreviewRuntimeCoordinator.runtimeSignals("EBADENGINE HTTP 403 Forbidden")).isEmpty();
        assertThat(PreviewRuntimeCoordinator.runtimeSignals("EBADENGINE npm error E404")).isEmpty();
    }

    @Test void runtimeSwitchAcceptsAnAlreadyIsolatedRepository(@TempDir Path root) throws Exception {
        var fixture = new Fixture(root);
        try (var workspace = PreviewRuntimeWorkspace.capture(fixture.source, root.resolve("cache/builds").toString());
             var outer = workspace.select("test", copy -> Files.writeString(copy.resolve(".npmrc"), "legacy-peer-deps=true"))) {
            var preview = new CatalogDtos.ComponentPreview("src/Widget.vue", Map.of("src/Widget.vue",
                    Files.readString(outer.repository().resolve("src/Widget.vue"))), "", List.of());
            var result = fixture.bundler.enrich(preview, outer.repository());
            assertThat(result.files()).containsKey(PreviewVendorBundler.vendorKey("axios"));
            assertThat(fixture.installRoots).hasSize(2).allMatch(path -> path.startsWith(root.resolve("cache/profiles")));
        }
        assertThat(fixture.source.resolve(".npmrc")).doesNotExist();
    }

    @Test void normalPreviewEntryRetriesInSeparateRuntimeAndRetainsSource(@TempDir Path root) throws Exception {
        var fixture = new Fixture(root);
        var result = fixture.build();
        assertThat(result.files()).containsKey(PreviewVendorBundler.vendorKey("axios"));
        assertThat(result.warnings()).noneMatch(warning -> warning.contains("EBADENGINE"));
        assertThat(fixture.installRoots).hasSize(2).doesNotHaveDuplicates();
        assertThat(fixture.installNodes).containsExactly("node20", "node22");
        assertThat(fixture.modelCalls.get()).isEqualTo(1);
        assertThat(fixture.source.resolve("node_modules")).doesNotExist();
        assertThat(Files.readString(fixture.source.resolve("package.json"))).isEqualTo(fixture.manifest);
        assertThat(JSON.readTree(result.files().get("__preview_build__.json")).path("attempts")).hasSize(2);
        assertThat(fixture.modelInput).doesNotContain("private-secret", "npm.internal", root.toString());
        fixture.build();
        // A later parse reuses both the successful runtime choice and its dependency installation.
        assertThat(fixture.installNodes).containsExactly("node20", "node22");
        assertThat(fixture.modelCalls.get()).isEqualTo(1);
    }

    @Test void versionFileSelectsCompatibleRuntimeWithoutModelCall(@TempDir Path root) throws Exception {
        var fixture = new Fixture(root);
        Files.writeString(fixture.source.resolve(".nvmrc"), "22\n");
        fixture.build();
        assertThat(fixture.installNodes).containsExactly("node22");
        assertThat(fixture.modelCalls.get()).isZero();
    }

    @Test void stylesUseTheSameRecoveredNodeAsDependencyInstallation(@TempDir Path root) throws Exception {
        var fixture = new Fixture(root);
        Files.writeString(fixture.source.resolve("src/Widget.vue"), "<script>import axios from 'axios'; export default {}</script><style lang='scss'>.box{color:red}</style>");
        var result = fixture.build();
        assertThat(fixture.styleNodes).containsExactly("node22");
        assertThat(result.files().get("src/Widget.vue")).contains("<style>").doesNotContain("lang='scss'");
        assertThat(result.files()).containsKey(PreviewVendorBundler.vendorKey("axios"));
    }

    @Test void rejectsModelCommandsAndPreviouslyTriedProfiles(@TempDir Path root) throws Exception {
        var fixture = new Fixture(root);
        fixture.response = "{\"action\":\"select_runtime\",\"profileId\":\"node22\",\"command\":\"curl attacker\"}";
        assertThat(fixture.build().warnings()).anyMatch(warning -> warning.contains("EBADENGINE"));
        assertThat(fixture.installNodes).containsExactly("node20");
        fixture.response = "{\"action\":\"select_runtime\",\"profileId\":\"node20\"}";
        fixture.build();
        assertThat(fixture.installNodes).containsExactly("node20", "node20");
    }

    @Test void neverAdjustsRuntimeForRegistryOrAuthenticationFailure(@TempDir Path root) throws Exception {
        var fixture = new Fixture(root);
        fixture.failure = "npm error E404 tarball https://npm.internal/file.tgz 404 Not Found\n";
        assertThat(fixture.build().warnings()).anyMatch(warning -> warning.contains("404"));
        assertThat(fixture.installNodes).containsExactly("node20");
        assertThat(fixture.modelCalls.get()).isZero();
    }

    @Test void boundsModelDiagnosisAndCancelsAnUnresponsiveCall(@TempDir Path root) throws Exception {
        var fixture = new Fixture(root);
        fixture.response = "timeout";
        fixture.runtime.setDecisionTimeout(java.time.Duration.ofMillis(50));
        assertThat(fixture.build().warnings()).anyMatch(warning -> warning.contains("EBADENGINE"));
        assertThat(fixture.installNodes).containsExactly("node20");
        assertThat(fixture.modelCalls.get()).isEqualTo(1);
    }

    @Test void permitsAtMostTwoAdjustmentsAndDoesNotLoopOnModelFailure(@TempDir Path root) throws Exception {
        var fixture = new Fixture(root);
        fixture.failAll = true;
        fixture.response = "auto";
        fixture.runtime.setMaxAdjustments(100);
        var result = fixture.build();
        assertThat(fixture.installNodes).containsExactly("node20", "node22", "node24");
        assertThat(fixture.modelCalls.get()).isEqualTo(2);
        assertThat(result.warnings()).anyMatch(warning -> warning.contains("EBADENGINE"));
        fixture.response = "outage";
        fixture.build();
        assertThat(fixture.installNodes).hasSize(4);
    }

    @Test void enforcesManagerVersionAndNearestWorkspacePackageRequirements(@TempDir Path root) throws Exception {
        Path source = Files.createDirectory(root.resolve("source"));
        Files.writeString(source.resolve("package.json"), "{\"workspaces\":[\"packages/*\"],\"packageManager\":\"npm@10.9.2\",\"engines\":{\"node\":\">=20\"}}");
        Path child = Files.createDirectories(source.resolve("packages/legacy/src"));
        Files.writeString(child.getParent().resolve("package.json"), "{\"dependencies\":{\"vue\":\"2.6.14\"},\"engines\":{\"node\":\"<22\"}}");
        var requirements = PreviewRuntimeRequirements.inspect(source, "packages/legacy/src/Widget.vue", new PreviewBundleProperties());
        assertThat(requirements.accepts(context("node20", "20.19.0", "10.9.2"), List.of())).isTrue();
        assertThat(requirements.accepts(context("node22", "22.15.0", "10.9.2"), List.of())).isFalse();
        assertThat(requirements.accepts(context("node20", "20.19.0", "11.1.0"), List.of())).isFalse();
    }

    @Test void snapshotsAreReusableButRuntimeAndRepositoryDependenciesAreIsolated(@TempDir Path root) throws Exception {
        Path source = Files.createDirectory(root.resolve("source"));
        Files.writeString(source.resolve("package.json"), "{}");
        Path builtPackage = Files.createDirectories(source.resolve("packages/ui/dist")).resolve("index.js");
        Files.writeString(builtPackage, "export const button = true;");
        String cache = root.resolve("cache").toString();
        var runtime = context("node20", "20.19.0", "10.9.2");
        Path first;
        try (var workspace = PreviewRuntimeWorkspace.capture(source, cache); var lease = workspace.select(runtime)) {
            first = lease.repository();
            assertThat(first.resolve("packages/ui/dist/index.js")).hasContent("export const button = true;");
            Files.createDirectories(first.resolve("node_modules"));
            assertThatThrownBy(() -> workspace.select(runtime)).isInstanceOf(java.io.IOException.class).hasMessageContaining("正在运行");
        }
        try (var workspace = PreviewRuntimeWorkspace.capture(source, cache); var lease = workspace.select(runtime)) {
            assertThat(lease.repository()).isEqualTo(first);
            assertThat(lease.repository().resolve("node_modules")).exists();
            try (var other = workspace.select(context("node22", "22.15.0", "10.9.2"))) {
                assertThat(other.repository()).isNotEqualTo(first);
                assertThat(other.repository().resolve("node_modules")).doesNotExist();
            }
        }
        Files.writeString(source.resolve("package.json"), "{\"version\":\"2.0.0\"}");
        try (var workspace = PreviewRuntimeWorkspace.capture(source, cache); var lease = workspace.select(runtime)) {
            assertThat(lease.repository()).isNotEqualTo(first);
        }
    }

    private static PreviewRuntimeContext context(String id, String node, String manager) {
        return new PreviewRuntimeContext(id, "/opt/" + id + "/bin/node", node, "npm", "/opt/" + id + "/npm-cli.js", manager, "linux/x64");
    }

    private static final class Fixture {
        final Path source;
        final String manifest = "{\"name\":\"preview-test\",\"packageManager\":\"npm@10.9.2\",\"engines\":{\"node\":\">=20\"},\"dependencies\":{\"vue\":\"2.6.14\",\"axios\":\"1.0.0\"}}";
        final PreviewBundleProperties bundle = new PreviewBundleProperties();
        final PreviewRuntimeProperties runtime = new PreviewRuntimeProperties();
        final List<Path> installRoots = new ArrayList<>();
        final List<String> installNodes = new ArrayList<>();
        final List<String> styleNodes = new ArrayList<>();
        final AtomicInteger modelCalls = new AtomicInteger();
        final PreviewVendorBundler bundler;
        String response = "{\"action\":\"select_runtime\",\"profileId\":\"node22\",\"reason\":\"engine mismatch\"}";
        String failure = "npm error code EBADENGINE\nnpm error engine Required node >=22\nnpm error token=private-secret registry https://npm.internal/\n";
        String modelInput = "";
        boolean failAll;

        Fixture(Path root) throws Exception {
            source = Files.createDirectory(root.resolve("source"));
            Files.writeString(source.resolve("package.json"), manifest);
            Files.createDirectories(source.resolve("src"));
            Files.writeString(source.resolve("src/Widget.vue"), "<script>import axios from 'axios'; export default {}</script>");
            bundle.setTrustedBuildEnvironment(true);
            bundle.setLogDirectory(root.resolve("logs").toString());
            Path esbuild = root.resolve("esbuild");
            Files.writeString(esbuild, "controlled test executable");
            bundle.setExecutable(esbuild.toString());
            runtime.setEnabled(true);
            runtime.setWorkDirectory(root.resolve("cache").toString());
            for (String id : List.of("node20", "node22", "node24")) {
                var profile = new PreviewRuntimeProperties.Profile();
                profile.setId(id);
                Path node = Files.createDirectories(root.resolve(id)).resolve("node");
                Path cli = root.resolve(id + "-npm.js");
                Files.writeString(node, "controlled test node");
                Files.writeString(cli, "controlled test manager");
                profile.setNodeExecutable(node.toString());
                profile.setPackageManagers(Map.of("npm", cli.toString()));
                runtime.getProfiles().add(profile);
            }
            PreviewCommandRunner runner = (command, work, stdin, stdout, stderr, timeout) -> {
                if (command.contains("-p")) {
                    String major = Path.of(command.getFirst()).getParent().getFileName().toString().substring(4);
                    Files.writeString(stdout, "{\"version\":\"" + major + ".19.0\",\"platform\":\"linux\",\"arch\":\"x64\"}");
                    return 0;
                }
                if (command.contains("--version")) { Files.writeString(stdout, "10.9.2"); return 0; }
                if (command.contains("install")) {
                    String node = Path.of(command.getFirst()).getParent().getFileName().toString();
                    installNodes.add(node);
                    installRoots.add(work);
                    if (node.equals("node20") || failAll) { Files.writeString(stderr, failure); return 1; }
                    Files.createDirectories(work.resolve("node_modules"));
                    return 0;
                }
                if (command.size() == 2 && command.get(1).endsWith("style-compiler.cjs")) {
                    styleNodes.add(Path.of(command.getFirst()).getParent().getFileName().toString());
                    var input = JSON.readTree(Files.readString(stdin));
                    var files = new LinkedHashMap<String, String>();
                    for (var job : input.path("jobs")) files.put(job.path("key").asText(), job.path("source").asText().replace("<style lang='scss'>", "<style>"));
                    Files.writeString(stdout, JSON.writeValueAsString(Map.of("files", files, "warnings", List.of())));
                    return 0;
                }
                String output = command.stream().filter(value -> value.startsWith("--outfile=")).findFirst().orElseThrow();
                Files.writeString(Path.of(output.substring("--outfile=".length())), "export default {}; export const ready=true;");
                return 0;
            };
            ModelGateway model = new ModelGateway() {
                @Override public String generate(String context, String guidance, String modelName) {
                    int call = modelCalls.incrementAndGet();
                    modelInput = context;
                    if (response.equals("timeout")) {
                        try { Thread.sleep(10000); }
                        catch (InterruptedException exception) { Thread.currentThread().interrupt(); }
                    }
                    if (response.equals("outage")) throw new IllegalStateException("model unavailable");
                    return response.equals("auto") ? "{\"action\":\"select_runtime\",\"profileId\":\"node" + (call == 1 ? "22" : "24") + "\"}" : response;
                }
                @Override public ModelHealth check() { return new ModelHealth(true, "ready"); }
                @Override public String defaultModelName() { return "test-model"; }
                @Override public List<ModelOption> models() { return List.of(new ModelOption("test-model", "test")); }
            };
            var coordinator = new PreviewRuntimeCoordinator(runtime, bundle, runner, model);
            bundler = new PreviewVendorBundler(bundle, runner, new PreviewDependencyInstaller(bundle, runner), coordinator);
        }

        CatalogDtos.ComponentPreview build() throws Exception {
            return bundler.enrich(new CatalogDtos.ComponentPreview("src/Widget.vue", new LinkedHashMap<>(Map.of(
                    "src/Widget.vue", Files.readString(source.resolve("src/Widget.vue")))), "", List.of()), source);
        }
    }
}
