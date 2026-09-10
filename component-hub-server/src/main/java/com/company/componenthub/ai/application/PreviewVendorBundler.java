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

    /**
     * 沙箱已预置的运行时依赖，不参与打包
     */
    private static final Set<String> SANDBOX_MODULES = Set.of("vue", "element-plus");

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

    /**
     * description : 创建预览依赖打包器
     *
     * @param properties 打包配置
     * @param runner 命令执行器
     * @param dependencyInstaller 仓库依赖安装器
     */
    public PreviewVendorBundler(PreviewBundleProperties properties, PreviewCommandRunner runner,
                                PreviewDependencyInstaller dependencyInstaller) {
        this.properties = properties;
        this.runner = runner;
        this.dependencyInstaller = dependencyInstaller;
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
        if (preview == null || workTree == null || !properties.isEnabled()) return preview;
        List<String> specifiers = collectSpecifiers(preview, aliases);
        if (specifiers.isEmpty()) return preview;
        if (!properties.isTrustedBuildEnvironment()) {
            return withWarnings(preview, List.of("服务端依赖构建未启用：请先配置独立低权限构建环境，再启用 trusted-build-environment；当前依赖按空实现降级。"));
        }
        List<String> installNotes = dependencyInstaller.ensure(workTree);
        if (!installNotes.isEmpty()) return withWarnings(preview, installNotes);
        Path executable = locateExecutable(workTree);
        if (executable == null) {
            return withWarnings(preview, List.of("未找到预览打包器（默认使用仓库内的 esbuild），第三方依赖仍按空实现降级；"
                    + "可通过 component-hub.preview.bundle.executable 指定打包器路径。"));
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
                Optional<String> bundle = bundle(executable, workTree, specifier);
                if (bundle.isEmpty()) {
                    warnings.add(specifier + "（打包失败，预览中按空实现降级）");
                    continue;
                }
                long bytes = bundle.get().getBytes(StandardCharsets.UTF_8).length;
                if (bytes > properties.getMaxSpecifierBytes()) {
                    warnings.add(specifier + "（打包结果 " + (bytes / 1024) + "KB 超过单个依赖上限，预览中按空实现降级）");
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
                return withWarnings(preview, List.of("预览依赖打包被中断，第三方依赖仍按空实现降级。"));
            } catch (IOException | RuntimeException exception) {
                log.warn("预览依赖打包失败：specifier={}，仓库={}，异常={}", specifier, workTree, exception.getMessage());
                warnings.add(specifier + "（打包失败：" + exception.getMessage() + "，预览中按空实现降级）");
            }
        }
        if (!overflow.isEmpty()) {
            warnings.add("预览最多打包 " + properties.getMaxSpecifiers() + " 个第三方依赖，以下依赖仍按空实现降级："
                    + String.join("、", overflow));
        }
        if (bundled == 0) return withWarnings(preview, warnings.subList(preview.warnings().size(), warnings.size()));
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
        return new CatalogDtos.ComponentPreview(preview.entryFile(), files, preview.defaultSlot(), warnings);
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
    private Optional<String> bundle(Path executable, Path workTree, String specifier) throws IOException, InterruptedException {
        Path workspace = Files.createTempDirectory("component-hub-preview-");
        try {
            Path stdin = workspace.resolve("entry.js");
            Path stdout = workspace.resolve("build.log");
            Path stderr = workspace.resolve("build.err");
            Path output = workspace.resolve("bundle.mjs");
            Files.writeString(stdin, bundleSource(specifier), StandardCharsets.UTF_8);
            List<String> command = bundleCommand(executable.toString(), output, specifier, properties.getExtraArgs());
            int exitCode = runner.run(command, workTree, stdin, stdout, stderr, properties.getTimeout());
            if (exitCode != 0 || !Files.isRegularFile(output)) {
                log.warn("预览依赖打包未成功：specifier={}，退出码={}，错误={}", specifier, exitCode, readQuietly(stderr));
                return Optional.empty();
            }
            return Optional.of(Files.readString(output, StandardCharsets.UTF_8));
        } finally {
            deleteQuietly(workspace);
        }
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
     * description : 读取日志文件内容，失败返回空串
     *
     * @param path 日志文件
     * @return 内容摘要
     */
    private static String readQuietly(Path path) {
        try {
            String content = Files.isRegularFile(path) ? Files.readString(path, StandardCharsets.UTF_8) : "";
            return content.length() > 500 ? content.substring(0, 500) + "..." : content;
        } catch (IOException exception) {
            return "";
        }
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
