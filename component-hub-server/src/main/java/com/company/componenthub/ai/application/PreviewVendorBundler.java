package com.company.componenthub.ai.application;

import com.company.componenthub.component.dto.CatalogDtos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * description : 预览第三方依赖打包器。
 * 沙箱里只有 Vue 与 Element Plus，企业依赖无法在浏览器端加载；
 * 这里在组件仓库目录内调用打包器（默认 esbuild，使用仓库自身的 node_modules），
 * 把每个外部依赖打成单个 ES 模块放进预览包，前端按约定路径直接取用。
 */
@Component
public class PreviewVendorBundler {
    /**
     * 日志
     */
    private static final Logger log = LoggerFactory.getLogger(PreviewVendorBundler.class);

    /**
     * 预览包内存放依赖打包产物的目录前缀
     */
    static final String VENDOR_DIRECTORY = "__preview_vendor__";
    private static final String RELAXED_WARNING = "预览采用非冻结依赖解析，实际安装版本可能与仓库锁文件不同；未改写源仓库清单或锁文件。";

    /**
     * 沙箱已预置的运行时依赖，不参与打包
     */
    private static final Set<String> SANDBOX_MODULES = Set.of("vue", "element-plus", "element-ui");

    /**
     * 样式预处理器模块名，沙箱按空模块处理，不参与打包
     */
    private static final Set<String> STYLE_PREPROCESSORS = Set.of("scss", "sass", "less", "stylus", "styl", "postcss");

    /**
     * Windows 下仓库内的打包器入口
     */
    private static final List<String> WINDOWS_SHIMS = List.of(
            "node_modules/.bin/esbuild.cmd", "node_modules/.bin/esbuild.exe", "node_modules/.bin/esbuild");

    /**
     * 类 Unix 下仓库内的打包器入口
     */
    private static final List<String> POSIX_SHIMS = List.of("node_modules/.bin/esbuild");

    /**
     * 打包配置
     */
    private final PreviewBundleProperties properties;

    /**
     * 打包命令执行器
     */
    private final PreviewCommandRunner runner;

    /**
     * 仓库依赖安装器
     */
    private final PreviewDependencyInstaller dependencyInstaller;
    private final PreviewRuntimeCoordinator runtimeCoordinator;
    private final PreviewDemoService demoService;

    /**
     * description : 创建预览依赖打包器
     *
     * @param properties 打包配置
     * @param runner 命令执行器
     * @param dependencyInstaller 仓库依赖安装器
     */
    public PreviewVendorBundler(PreviewBundleProperties properties, PreviewCommandRunner runner,
                                PreviewDependencyInstaller dependencyInstaller) {
        this(properties, runner, dependencyInstaller, null);
    }

    public PreviewVendorBundler(PreviewBundleProperties properties, PreviewCommandRunner runner,
                                PreviewDependencyInstaller dependencyInstaller, PreviewRuntimeCoordinator runtimeCoordinator) {
        this(properties, runner, dependencyInstaller, runtimeCoordinator, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public PreviewVendorBundler(PreviewBundleProperties properties, PreviewCommandRunner runner,
                                PreviewDependencyInstaller dependencyInstaller, PreviewRuntimeCoordinator runtimeCoordinator,
                                PreviewDemoService demoService) {
        this.properties = properties;
        this.runner = runner;
        this.dependencyInstaller = dependencyInstaller;
        this.runtimeCoordinator = runtimeCoordinator;
        this.demoService = demoService;
    }

    /**
     * description : 把预览包内引用的企业依赖打包后合并进预览包
     *
     * @param preview 预览包
     * @param workTree 组件仓库工作目录
     * @return 合并后的预览包；未打包任何依赖时原样返回
     */
    public CatalogDtos.ComponentPreview enrich(CatalogDtos.ComponentPreview preview, Path workTree) {
        return enrich(preview, workTree, Map.of());
    }

    /**
     * description : 把预览包内引用的企业依赖打包后合并进预览包
     *
     * @param preview 预览包
     * @param workTree 组件仓库工作目录
     * @param aliases 仓库路径别名，命中别名的声明属于仓库内部依赖，不参与打包
     * @return 合并后的预览包；未打包任何依赖时原样返回
     */
    public CatalogDtos.ComponentPreview enrich(CatalogDtos.ComponentPreview preview, Path workTree,
                                               Map<String, String> aliases) {
        if (preview == null || workTree == null) return preview;
        CatalogDtos.ComponentPreview built;
        Path[] finalRepository = { workTree };
        PreviewRuntimeContext[] finalRuntime = { null };
        if (properties.isEnabled() && runtimeCoordinator != null && runtimeCoordinator.enabled()) {
            built = runtimeCoordinator.build(preview, workTree, (repository, runtime) -> {
                finalRepository[0] = repository;
                finalRuntime[0] = runtime;
                return enrich(preview, repository, aliases, runtime);
            });
        } else {
            built = enrich(preview, workTree, aliases, null);
        }
        // Run once after runtime retries; a demo failure must never trigger dependency reinstall/version changes.
        return demoService == null ? built : demoService.enrich(built, workTree, finalRepository[0], finalRuntime[0]);
    }

    private CatalogDtos.ComponentPreview enrich(CatalogDtos.ComponentPreview preview, Path workTree,
                                                Map<String, String> aliases, PreviewRuntimeContext runtime) {
        // Cache success AND failure for this one parse only. A failed workspace install must
        // not run again for styles and every JS dependency; a new parse can still retry.
        Map<Path, List<String>> installations = new LinkedHashMap<>();
        preview = PreviewRuntimeDetector.enrich(preview, workTree);
        preview = new PreviewStyleCompiler(properties, runner, dependencyInstaller).enrich(preview, workTree, aliases, installations, runtime);
        if (!properties.isStrictLockfile() && installations.values().stream().anyMatch(List::isEmpty)) {
            preview = withWarnings(preview, List.of(RELAXED_WARNING));
        }
        // Style-only components may have installed Vue while there are no vendor JS imports.
        preview = PreviewRuntimeDetector.enrich(preview, workTree);
        if (preview == null || workTree == null || !properties.isEnabled()) return preview;
        List<String> specifiers = collectSpecifiers(preview, aliases);
        if (specifiers.isEmpty()) return preview;
        if (!properties.isTrustedBuildEnvironment()) {
            return withWarnings(preview, List.of("服务端依赖构建未启用：请在对应环境配置里打开 "
                    + "component-hub.preview.bundle.trusted-build-environment（内网还需保证组件仓库能访问 npm 源，"
                    + "私有源通过 registry 指定）；引用未构建模块的预览暂不可用。"));
        }
        LinkedHashMap<String, String> files = new LinkedHashMap<>(preview.files());
        List<String> warnings = new ArrayList<>(preview.warnings());
        long totalBytes = totalBytes(files);
        int bundled = 0;
        int attempted = 0;
        List<String> overflow = new ArrayList<>();
        for (String specifier : specifiers) {
            if (attempted >= properties.getMaxSpecifiers()) {
                overflow.add(specifier);
                continue;
            }
            try {
                attempted++;
                var context = dependencyContext(preview, workTree, specifier);
                List<String> installNotes = installations.computeIfAbsent(context.installDirectory(), directory -> dependencyInstaller.ensure(directory, runtime));
                if (!installNotes.isEmpty()) {
                    for (String note : installNotes) if (!warnings.contains(note)) warnings.add(note);
                    continue;
                }
                verifySharedResolution(preview, workTree, specifier, context);
                Path executable = locateExecutable(context.packageDirectory(), context.installDirectory());
                if (executable == null) {
                    warnings.add("未找到预览打包器：" + context.packageDirectory()
                            + "；请通过 executable 指定受控 esbuild 路径（安装禁用生命周期脚本）。");
                    continue;
                }
                Optional<String> bundle = bundle(executable, context.packageDirectory(), specifier, runtime);
                if (bundle.isEmpty()) {
                    warnings.add(specifier + "（打包失败，引用该模块的预览暂不可用）");
                    continue;
                }
                long bytes = bundle.get().getBytes(StandardCharsets.UTF_8).length;
                if (bytes > properties.getMaxSpecifierBytes()) {
                    warnings.add(specifier + "（打包结果 " + (bytes / 1024) + "KB 超过单个依赖上限，引用该模块的预览暂不可用）");
                    continue;
                }
                if (totalBytes + bytes > properties.getMaxTotalBytes()) {
                    warnings.add(specifier + "（预览包将达到总大小上限，该依赖未打包）");
                    continue;
                }
                files.put(vendorKey(specifier), bundle.get());
                totalBytes += bytes;
                bundled++;
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                return withWarnings(preview, List.of("预览依赖打包被中断，引用未构建模块的预览暂不可用。"));
            } catch (IOException | RuntimeException exception) {
                log.warn("预览依赖打包失败：specifier={}，仓库={}，异常={}", specifier, workTree, exception.getMessage());
                warnings.add(specifier + "（打包失败：" + exception.getMessage() + "，引用该模块的预览暂不可用）");
            }
        }
        if (!overflow.isEmpty()) {
            warnings.add("预览最多打包 " + properties.getMaxSpecifiers() + " 个第三方依赖，以下依赖未构建："
                    + String.join("、", overflow));
        }
        if (!properties.isStrictLockfile() && installations.values().stream().anyMatch(List::isEmpty) && !warnings.contains(RELAXED_WARNING)) {
            warnings.add(RELAXED_WARNING);
        }
        if (bundled == 0) return PreviewRuntimeDetector.enrich(
                withWarnings(preview, warnings.subList(preview.warnings().size(), warnings.size())), workTree);
        // 打包成功后要重写组装器写下的“未预置”提示，否则提示会与真实情况矛盾
        warnings.removeIf(item -> item.startsWith(PreviewAssembler.SANDBOX_WARNING_PREFIX));
        List<String> stillMissing = specifiers.stream()
                .filter(specifier -> !files.containsKey(vendorKey(specifier)))
                .map(RepositoryImportGraph::packageName)
                .distinct()
                .sorted()
                .toList();
        if (!stillMissing.isEmpty()) {
            warnings.add(PreviewAssembler.SANDBOX_WARNING_PREFIX + String.join("、", stillMissing));
        }
        log.info("预览依赖打包完成：仓库={}，成功 {} 个，打包后预览包 {} 字节", workTree, bundled, totalBytes);
        return PreviewRuntimeDetector.enrich(new CatalogDtos.ComponentPreview(preview.entryFile(), files, preview.defaultSlot(), warnings), workTree);
    }

    /**
     * description : 收集预览包中需要打包的企业依赖
     *
     * @param preview 预览包
     * @param aliases 仓库路径别名
     * @return 依赖声明列表，按名称排序以保证多次解析结果一致
     */
    static List<String> collectSpecifiers(CatalogDtos.ComponentPreview preview, Map<String, String> aliases) {
        Set<String> found = new LinkedHashSet<>();
        for (String content : preview.files().values()) {
            for (String specifier : RepositoryImportGraph.runtimeSpecifiers(content)) {
                if (!RepositoryImportGraph.isExternalSpecifier(specifier)) continue;
                if (RepositoryImportGraph.isAssetSpecifier(specifier)) continue;
                if (RepositoryImportGraph.isAliasSpecifier(aliases, specifier)) continue;
                String name = RepositoryImportGraph.packageName(specifier);
                if (SANDBOX_MODULES.contains(name) || STYLE_PREPROCESSORS.contains(name)) continue;
                found.add(RepositoryImportGraph.cleanSpecifier(specifier));
            }
        }
        // DTO 使用 Map.copyOf 保存源码包，遍历顺序不保证，排序后再打包才能保证结果可复现
        return found.stream().sorted().toList();
    }

    /**
     * description : 收集预览包中需要打包的企业依赖
     *
     * @param preview 预览包
     * @return 依赖声明列表
     */
    static List<String> collectSpecifiers(CatalogDtos.ComponentPreview preview) {
        return collectSpecifiers(preview, Map.of());
    }

    /**
     * description : 生成依赖打包产物在预览包中的路径，前端按同一规则查找
     *
     * @param specifier 依赖声明
     * @return 预览包内的文件路径
     */
    static String vendorKey(String specifier) {
        String encoded = RepositoryImportGraph.cleanSpecifier(specifier)
                .replace("~", "~~")
                .replace("@", "~a")
                .replace("/", "~s");
        return VENDOR_DIRECTORY + "/" + encoded + ".mjs";
    }

    /**
     * description : 生成打包入口源码，同时兼容默认导出与具名导出
     *
     * @param specifier 依赖声明
     * @return 入口源码
     */
    static String bundleSource(String specifier) {
        String name = RepositoryImportGraph.cleanSpecifier(specifier);
        return "import * as __previewModule from '" + name + "'\n"
                + "export * from '" + name + "'\n"
                + "export const __componentHubPreviewExports = __previewModule\n"
                + "export default (__previewModule && __previewModule.default !== undefined) ? __previewModule.default : __previewModule\n";
    }

    /**
     * description : 组装打包命令：浏览器平台、ES 模块、最小化，Vue 与 Element Plus 保持外部依赖
     *
     * @param executable 打包器路径
     * @param output 产物路径
     * @param specifier 依赖声明
     * @param extraArgs 额外参数
     * @return 命令与参数
     */
    static List<String> bundleCommand(String executable, Path output, String specifier, List<String> extraArgs) {
        List<String> command = new ArrayList<>(List.of(
                executable,
                "--bundle",
                "--format=esm",
                "--platform=browser",
                "--target=es2020",
                "--minify",
                "--charset=utf8",
                "--log-level=error",
                "--external:vue",
                "--external:vue/*",
                "--external:element-plus",
                "--external:element-plus/*",
                "--external:element-ui",
                "--external:element-ui/*",
                "--define:process.env.NODE_ENV=\"production\"",
                "--sourcefile=" + RepositoryImportGraph.cleanSpecifier(specifier),
                "--outfile=" + output.toAbsolutePath()));
        command.addAll(extraArgs);
        return command;
    }

    /**
     * description : 在仓库依赖中探测打包器
     *
     * @param workTree 仓库工作目录
     * @return 打包器路径，未找到返回 null
     */
    Path locateExecutable(Path workTree) {
        if (!properties.getExecutable().isBlank()) {
            Path configured = Path.of(properties.getExecutable());
            return Files.isRegularFile(configured) ? configured : null;
        }
        List<String> shims = isWindows() ? WINDOWS_SHIMS : POSIX_SHIMS;
        for (String shim : shims) {
            Path candidate = workTree.resolve(shim);
            if (Files.isRegularFile(candidate)) return candidate;
        }
        return null;
    }

    private Path locateExecutable(Path packageDirectory, Path installDirectory) {
        for (Path cursor = packageDirectory; cursor != null && cursor.startsWith(installDirectory); cursor = cursor.getParent()) {
            Path executable = locateExecutable(cursor);
            if (executable != null) return executable.toAbsolutePath();
        }
        return null;
    }

    private PreviewRepositoryLayout.Context dependencyContext(CatalogDtos.ComponentPreview preview, Path repository,
                                                               String specifier) throws IOException {
        PreviewRepositoryLayout.Context context = null;
        for (Map.Entry<String, String> source : preview.files().entrySet()) {
            boolean imports = RepositoryImportGraph.runtimeSpecifiers(source.getValue()).stream()
                    .map(RepositoryImportGraph::cleanSpecifier).anyMatch(specifier::equals);
            if (!imports) continue;
            var owner = PreviewRepositoryLayout.resolve(repository, source.getKey());
            if (context != null && !context.installDirectory().equals(owner.installDirectory())) {
                // A single module key cannot safely represent different versions from two workspace packages.
                throw new IOException(specifier + " 被多个 package 引用，当前预览不支持跨 package 的多版本合并；请拆分预览入口");
            }
            context = owner;
        }
        return context != null ? context : PreviewRepositoryLayout.resolve(repository, preview.entryFile());
    }

    private void verifySharedResolution(CatalogDtos.ComponentPreview preview, Path repository, String specifier,
                                        PreviewRepositoryLayout.Context chosen) throws IOException {
        Path resolved = null;
        for (Map.Entry<String, String> source : preview.files().entrySet()) {
            if (RepositoryImportGraph.runtimeSpecifiers(source.getValue()).stream()
                    .map(RepositoryImportGraph::cleanSpecifier).noneMatch(specifier::equals)) continue;
            var owner = PreviewRepositoryLayout.resolve(repository, source.getKey());
            if (owner.packageDirectory().equals(chosen.packageDirectory())) continue;
            if (resolved == null) resolved = resolvedPackage(chosen, specifier);
            Path other = resolvedPackage(owner, specifier);
            if (resolved == null || !resolved.equals(other)) {
                throw new IOException(specifier + " 在不同 package 解析到不同依赖；当前预览不支持跨 package 的多版本合并，请拆分预览入口");
            }
        }
    }

    private Path resolvedPackage(PreviewRepositoryLayout.Context owner, String specifier) throws IOException {
        for (Path cursor = owner.packageDirectory(); cursor != null && cursor.startsWith(owner.repository()); cursor = cursor.getParent()) {
            Path dependency = cursor.resolve("node_modules").resolve(RepositoryImportGraph.packageName(specifier));
            if (Files.isDirectory(dependency)) {
                Path real = dependency.toRealPath();
                if (!real.startsWith(owner.repository())) throw new IOException("依赖链接指向仓库外部：" + specifier);
                return real;
            }
        }
        return null;
    }

    /**
     * description : 执行单个依赖的打包
     *
     * @param executable 打包器路径
     * @param workTree 仓库工作目录
     * @param specifier 依赖声明
     * @return 打包产物源码，失败返回空
     * @throws IOException 执行失败
     * @throws InterruptedException 线程被中断
     */
    private Optional<String> bundle(Path executable, Path workTree, String specifier, PreviewRuntimeContext runtime) throws IOException, InterruptedException {
        Path workspace = Files.createTempDirectory("component-hub-preview-");
        boolean archived = false;
        List<String> command = List.of();
        String status = "启动失败";
        try {
            Path stdin = workspace.resolve("entry.js");
            Path stdout = workspace.resolve("build.log");
            Path stderr = workspace.resolve("build.err");
            Path output = workspace.resolve("bundle.mjs");
            Files.writeString(stdin, bundleSource(specifier), StandardCharsets.UTF_8);
            command = bundleCommand(executable.toString(), output, specifier, properties.getExtraArgs());
            if (runtime != null) command = runtimeBundleCommand(command, executable, runtime);
            int exitCode = runner.run(command, workTree, stdin, stdout, stderr, properties.getTimeout(), runtime);
            status = "exit=" + exitCode;
            Path diagnostic = PreviewBuildDiagnostics.persist(properties, workTree, "bundle-" + Integer.toHexString(specifier.hashCode()),
                    command, status, PreviewBuildDiagnostics.read(stdout), PreviewBuildDiagnostics.read(stderr));
            archived = true;
            if (exitCode != 0 || !Files.isRegularFile(output)) {
                throw new IOException("预览依赖打包失败：" + PreviewBuildDiagnostics.summary(PreviewBuildDiagnostics.read(stderr))
                        + "；构建日志：" + diagnostic);
            }
            return Optional.of(Files.readString(output, StandardCharsets.UTF_8));
        } finally {
            if (!archived) {
                try {
                    PreviewBuildDiagnostics.persist(properties, workTree, "bundle-" + Integer.toHexString(specifier.hashCode()), command,
                            status + "（命令异常或中断）", PreviewBuildDiagnostics.read(workspace.resolve("build.log")), PreviewBuildDiagnostics.read(workspace.resolve("build.err")));
                    archived = true;
                } catch (IOException exception) { log.warn("打包日志归档失败，保留临时诊断目录：{}", workspace); }
            }
            if (archived) deleteQuietly(workspace);
        }
    }

    private static List<String> runtimeBundleCommand(List<String> command, Path executable, PreviewRuntimeContext runtime) throws IOException {
        Path script = executable.toRealPath();
        if (executable.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".cmd")) {
            script = executable.getParent().resolve("../esbuild/bin/esbuild").normalize();
            if (!Files.isRegularFile(script)) throw new IOException("运行环境构建需要 esbuild 的 JS CLI 入口，无法解析 " + executable);
        }
        boolean javascript;
        try (var input = Files.newInputStream(script)) {
            String header = new String(input.readNBytes(160), StandardCharsets.UTF_8);
            javascript = header.startsWith("#!") && header.lines().findFirst().orElse("").contains("node");
        }
        if (!javascript) return command; // Native esbuild binaries run directly.
        var selected = new ArrayList<>(List.of(runtime.nodeExecutable(), script.toString()));
        selected.addAll(command.subList(1, command.size()));
        return List.copyOf(selected);
    }

    /**
     * description : 在预览包末尾追加提示
     *
     * @param preview 预览包
     * @param extra 追加的提示
     * @return 新的预览包
     */
    private CatalogDtos.ComponentPreview withWarnings(CatalogDtos.ComponentPreview preview, List<String> extra) {
        if (extra.isEmpty()) return preview;
        List<String> warnings = new ArrayList<>(preview.warnings());
        warnings.addAll(extra);
        return new CatalogDtos.ComponentPreview(preview.entryFile(), preview.files(), preview.defaultSlot(), warnings);
    }

    /**
     * description : 统计预览包字节数
     *
     * @param files 源码包
     * @return 字节数
     */
    private static long totalBytes(Map<String, String> files) {
        long total = 0;
        for (Map.Entry<String, String> entry : files.entrySet()) {
            total += entry.getKey().getBytes(StandardCharsets.UTF_8).length;
            total += entry.getValue().getBytes(StandardCharsets.UTF_8).length;
        }
        return total;
    }

    /**
     * description : 递归删除临时目录，失败只记录日志
     *
     * @param directory 目录
     */
    private static void deleteQuietly(Path directory) {
        try (var stream = Files.walk(directory)) {
            stream.sorted((left, right) -> right.getNameCount() - left.getNameCount())
                    .forEach(path -> {
                        try {
                            Files.deleteIfExists(path);
                        } catch (IOException ignored) {
                            // 临时目录清理失败不影响预览结果
                        }
                    });
        } catch (IOException exception) {
            log.debug("预览临时目录清理失败：{}", directory);
        }
    }

    /**
     * description : 判断当前系统是否为 Windows
     *
     * @return 判断结果
     */
    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
