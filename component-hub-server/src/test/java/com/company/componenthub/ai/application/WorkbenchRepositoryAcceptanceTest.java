package com.company.componenthub.ai.application;

import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** 可选的本地示例仓库验收；交付目录不携带 test-data 时跳过，不访问数据库或模型。 */
class WorkbenchRepositoryAcceptanceTest {
    private static final Path TEMPLATE = Path.of("..", "test-data", "examples", "workbench").toAbsolutePath().normalize();
    private static final Path LOCAL = Path.of("..", "test-data", "repositories", "workbench").toAbsolutePath().normalize();
    private static final Path ROOT = Files.isRegularFile(LOCAL.resolve("package.json")) ? LOCAL : TEMPLATE;
    private static final List<String> COMPONENTS = List.of(
            "HubButton", "StatusTag", "MetricCard", "FilterBar", "UserTable", "UserForm", "DashboardPanel", "AuditSummary");

    /** 在读取任何组件或克隆模板前检查外置夹具，避免独立后端工程打包依赖本机测试资料。 */
    @BeforeEach
    void requiresOptionalWorkbenchRepository() {
        assumeTrue(Files.isRegularFile(ROOT.resolve("package.json")),
                "未提供可选 Workbench 示例仓库；本组本地验收需 test-data/examples/workbench 或 test-data/repositories/workbench");
    }

    @Test
    void uploadCanUniquelyLocateAllEightComponents() throws Exception {
        for (String component : COMPONENTS) {
            Path entry = ROOT.resolve("src/components/" + component + "/index.vue");
            assertThat(RepositoryUploadLocator.locate(ROOT, "index.vue", Files.readAllBytes(entry))).isEqualTo(entry);
        }
    }

    @Test
    void collectsAndAssemblesCompleteBusinessPanel() {
        String entry = "src/components/DashboardPanel/index.vue";
        var resolution = RepositoryImportGraph.resolve(ROOT, ROOT.resolve(entry), 2 * 1024 * 1024);
        assertThat(resolution.skipped()).isEmpty();
        assertThat(resolution.packagedFiles()).contains(
                entry, "src/components/MetricCard/index.vue", "src/components/MetricCard/types.ts",
                "src/components/MetricCard/labels.json", "src/components/MetricCard/metric-card.css",
                "src/components/StatusTag/index.vue", "src/components/FilterBar/index.vue",
                "src/components/UserTable/index.vue", "src/composables/useUserDirectory.ts",
                "src/api/users.ts", "src/mocks/users.ts", "src/types/user.ts",
                "src/utils/format.ts", "src/theme/tokens.ts");
        var draft = new RuleDraftParser().parse(entry, "BUSINESS", resolution.context());
        var preview = new PreviewAssembler().assemble(entry, resolution.context(), draft, false, resolution.aliases());
        assertThat(preview).isNotNull();
        assertThat(preview.entryFile()).isEqualTo(entry);
        assertThat(preview.warnings()).isEmpty();
        assertThat(preview.files()).containsKey("src/theme/tokens.ts");
    }

    @Test
    void privatePackageIsBundledInAnExplicitlyTrustedLocalTest() {
        String entry = "src/components/AuditSummary/index.vue";
        var resolution = RepositoryImportGraph.resolve(ROOT, ROOT.resolve(entry), 2 * 1024 * 1024);
        var draft = new RuleDraftParser().parse(entry, "BUSINESS", resolution.context());
        var preview = new PreviewAssembler().assemble(entry, resolution.context(), draft, false, resolution.aliases());
        assertThat(preview.warnings()).anyMatch(warning -> warning.contains("@workbench/utils"));

        String shim = System.getProperty("os.name", "").toLowerCase().contains("win") ? "esbuild.cmd" : "esbuild";
        Path executable = Path.of("..", "component-hub-web", "node_modules", ".bin", shim).toAbsolutePath().normalize();
        assumeTrue(Files.isRegularFile(executable) && Files.isDirectory(ROOT.resolve("node_modules/@workbench/utils")),
                "真实私有依赖打包验收需要初始化示例仓库、npm ci 和主前端 esbuild");
        PreviewBundleProperties properties = new PreviewBundleProperties();
        properties.setTrustedBuildEnvironment(true);
        properties.setInstallDependencies(false);
        properties.setExecutable(executable.toString());
        properties.setTimeout(Duration.ofSeconds(60));
        var runner = new ProcessPreviewCommandRunner(properties);
        var bundler = new PreviewVendorBundler(properties, runner, new PreviewDependencyInstaller(properties, runner));
        var enriched = bundler.enrich(preview, ROOT, resolution.aliases());
        assertThat(enriched.files()).containsKey(PreviewVendorBundler.vendorKey("@workbench/utils"));
        assertThat(enriched.warnings()).noneMatch(warning -> warning.contains("未在预览沙箱中预置"));
    }

    @Test
    void gitCloneContainsSourcesAndLockfileButNoInstalledDependencies(@TempDir Path temp) throws Exception {
        Path source = ROOT;
        if (!Files.isDirectory(ROOT.resolve(".git"))) {
            // 主工程交付的是普通源码模板；CI 中临时初始化，避免依赖未交付的嵌套 Git 元数据。
            source = temp.resolve("source");
            Path finalSource = source;
            Files.walkFileTree(ROOT, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attributes) throws IOException {
                    if (!path.equals(ROOT) && List.of(".git", "node_modules", "dist", "coverage").contains(path.getFileName().toString())) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    Files.createDirectories(finalSource.resolve(ROOT.relativize(path)));
                    return FileVisitResult.CONTINUE;
                }
                @Override
                public FileVisitResult visitFile(Path path, BasicFileAttributes attributes) throws IOException {
                    Files.copy(path, finalSource.resolve(ROOT.relativize(path)));
                    return FileVisitResult.CONTINUE;
                }
            });
            try (Git git = Git.init().setInitialBranch("main").setDirectory(source.toFile()).call()) {
                git.add().addFilepattern(".").call();
                git.commit().setMessage("Initialize Workbench test source")
                        .setAuthor("Component Hub Demo", "demo@example.invalid")
                        .setCommitter("Component Hub Demo", "demo@example.invalid").call();
            }
        }
        try (Git ignored = Git.cloneRepository().setURI(source.toUri().toString())
                .setBranch("main").setDirectory(temp.resolve("clone").toFile()).call()) {
            assertThat(temp.resolve("clone/src/components/DashboardPanel/index.vue")).exists();
            assertThat(temp.resolve("clone/package-lock.json")).exists();
            assertThat(temp.resolve("clone/node_modules")).doesNotExist();
            assertThat(temp.resolve("clone/packages/workbench-utils/src/index.js")).exists();
        }
    }
}
