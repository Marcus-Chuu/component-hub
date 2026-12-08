package com.company.componenthub.ai.application;

import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * description : 用 sample-repository-nimbus 模拟仓库做端到端验收：
 * import 图收集依赖 → 组装预览包 → 服务端打包企业依赖。
 * 不依赖数据库与模型，可以直接在本地跑。
 */
class PreviewPipelineAcceptanceTest {
    /**
     * 模拟仓库目录
     */
    private static final Path REPOSITORY = Path.of("..", "test-data", "repositories", "nimbus").toAbsolutePath().normalize();

    /**
     * 主验收组件入口
     */
    private static final String ENTRY = "src/components/DataCard/index.vue";

    /**
     * 仓库配置里手填的路径别名，与 README 中的注册说明一致
     */
    private static final String CONFIGURED_ALIASES = "@=src,@theme=src/theme";

    /**
     * description : 打包器入口相对路径
     *
     * @return 相对路径
     */
    private static String esbuildShim() {
        return System.getProperty("os.name", "").toLowerCase().contains("win")
                ? "node_modules/.bin/esbuild.cmd" : "node_modules/.bin/esbuild";
    }

    /**
     * description : 组装模拟仓库的预览包
     *
     * @return 预览包
     */
    private static com.company.componenthub.component.dto.CatalogDtos.ComponentPreview assemblePreview() {
        Path entry = REPOSITORY.resolve(ENTRY);
        var resolution = RepositoryImportGraph.resolve(REPOSITORY, entry, 2 * 1024 * 1024, CONFIGURED_ALIASES);
        var draft = new RuleDraftParser().parse(ENTRY, "BASE", resolution.context());
        return new PreviewAssembler().assemble(ENTRY, resolution.context(), draft, false, resolution.aliases());
    }

    @Test
    void clonesTheMockRepositoryIntoAWorkTree(@TempDir Path target) throws Exception {
        assumeTrue(Files.isDirectory(REPOSITORY.resolve(".git")), "模拟仓库还不是 git 仓库");

        Path clone = target.resolve("clone");
        try (Git git = Git.cloneRepository()
                .setURI(REPOSITORY.toUri().toString())
                .setDirectory(clone.toFile())
                .setBranch("main")
                .call()) {
            assertThat(git.getRepository().getBranch()).isEqualTo("main");
        }

        assertThat(clone.resolve(ENTRY)).exists();
        assertThat(clone.resolve("packages/nimbus-ui/package.json")).exists();
        // 克隆出来的工作区没有依赖，正是安装器要处理的场景
        assertThat(clone.resolve("node_modules")).doesNotExist();
    }

    @Test
    void collectsEveryRealDependencyOfTheEntry() {
        assumeTrue(Files.isDirectory(REPOSITORY), "缺少模拟仓库目录 sample-repository-nimbus");

        var resolution = RepositoryImportGraph.resolve(REPOSITORY, REPOSITORY.resolve(ENTRY), 2 * 1024 * 1024,
                CONFIGURED_ALIASES);

        // 入口同目录的关联文件
        assertThat(resolution.packagedFiles()).contains(
                ENTRY,
                "src/components/DataCard/types.ts",
                "src/components/DataCard/index.scss",
                "src/components/DataCard/columns.json");
        // 跨目录依赖、@/ 别名与仓库配置别名：旧的“入口目录向下三层盲扫”会漏掉这些文件
        assertThat(resolution.packagedFiles()).contains(
                "src/hooks/useFormatNumber.ts",
                "src/utils/date.ts",
                "src/theme/tokens.ts");
        // 静态资源不进入源码包，也不报缺失
        assertThat(resolution.packagedFiles()).noneMatch(name -> name.endsWith(".svg"));
        assertThat(resolution.skipped()).isEmpty();
    }

    @Test
    void missesConfiguredAliasDependencyWithoutRepositoryConfiguration() {
        assumeTrue(Files.isDirectory(REPOSITORY), "缺少模拟仓库目录 sample-repository-nimbus");

        // 不填「路径别名」时 @theme/tokens 解析不到，正好验证这个配置项确实是生效的
        var withoutAlias = RepositoryImportGraph.resolve(REPOSITORY, REPOSITORY.resolve(ENTRY), 2 * 1024 * 1024);

        assertThat(withoutAlias.packagedFiles()).doesNotContain("src/theme/tokens.ts");
        assertThat(withoutAlias.packagedFiles()).contains("src/hooks/useFormatNumber.ts");
    }

    @Test
    void assemblesPreviewPackageWithAccurateWarnings() {
        assumeTrue(Files.isDirectory(REPOSITORY), "缺少模拟仓库目录 sample-repository-nimbus");

        var preview = assemblePreview();

        assertThat(preview).isNotNull();
        assertThat(preview.entryFile()).isEqualTo(ENTRY);
        assertThat(preview.files()).containsKeys(
                ENTRY,
                "src/hooks/useFormatNumber.ts",
                "src/utils/date.ts",
                "src/theme/tokens.ts",
                "src/components/DataCard/columns.json");
        // 依赖关系完整：不应出现“关联文件没有进入预览包”的告警
        assertThat(preview.warnings()).noneMatch(item -> item.contains("没有进入预览包"));
        // 企业依赖如实提示：默认情况下沙箱里没有它们
        assertThat(preview.warnings()).anyMatch(item -> item.contains("nimbus-utils"));
        assertThat(preview.warnings()).anyMatch(item -> item.contains("@nimbus/ui"));
    }

    @Test
    void bundlesEnterpriseDependenciesIntoThePreviewPackage() throws IOException {
        assumeTrue(Files.isDirectory(REPOSITORY), "缺少模拟仓库目录 sample-repository-nimbus");
        assumeTrue(Files.isDirectory(REPOSITORY.resolve("node_modules")),
                "请先在 sample-repository-nimbus 执行 npm install");

        Path esbuild = Path.of("..", "component-hub-web", esbuildShim()).toAbsolutePath().normalize();
        assumeTrue(Files.isRegularFile(esbuild), "本机没有可用的 esbuild，跳过真实打包校验");

        PreviewBundleProperties properties = new PreviewBundleProperties();
        properties.setTrustedBuildEnvironment(true);
        properties.setInstallDependencies(false);
        properties.setTimeout(Duration.ofSeconds(60));
        properties.setExecutable(esbuild.toString());
        PreviewCommandRunner runner = new ProcessPreviewCommandRunner(properties);
        var bundler = new PreviewVendorBundler(properties, runner, new PreviewDependencyInstaller(properties, runner));

        var preview = assemblePreview();
        var enriched = bundler.enrich(preview, REPOSITORY,
                RepositoryImportGraph.aliases(REPOSITORY, CONFIGURED_ALIASES));

        String utilsKey = PreviewVendorBundler.vendorKey("nimbus-utils");
        String uiKey = PreviewVendorBundler.vendorKey("@nimbus/ui");
        assertThat(enriched.files()).containsKeys(utilsKey, uiKey);
        assertThat(enriched.files().get(utilsKey)).contains("formatCompact");
        assertThat(enriched.files().get(uiKey)).contains("NimbusBadge");
        // Vue 必须保持外部依赖，组件才能和主应用共用同一个实例（压缩后形如 import{h as a}from"vue"）
        assertThat(enriched.files().get(uiKey)).contains("\"vue\"");
        // 打包成功后不应再出现“未在预览沙箱中预置”的提示
        assertThat(enriched.warnings()).noneMatch(item -> item.contains("未在预览沙箱中预置"));
    }
}
