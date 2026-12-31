package com.company.componenthub.ai.application;

import com.company.componenthub.component.dto.CatalogDtos.ComponentPreview;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** 只在应用独占的快照副本安装依赖。管理页面的修改从下一次构建开始生效。 */
@Component
public final class PreviewSandbox {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> REPO_CONFIG = Set.of(".npmrc", ".yarnrc", ".yarnrc.yml", ".pnpmfile.cjs", "pnpmfile.cjs");
    private static final java.util.regex.Pattern STYLE_SOURCE = java.util.regex.Pattern.compile(
            "(?is)<style\\b[^>]*?\\bsrc\\s*=\\s*['\"]([^'\"]+)['\"]");
    private final PreviewBuildSettings settings;

    public PreviewSandbox(PreviewBuildSettings settings) { this.settings = settings; }

    ComponentPreview build(ComponentPreview preview, Path repository, Map<String, String> aliases,
                           PreviewRuntimeCoordinator coordinator, PreviewDemoService demo) {
        return build(preview, repository, aliases, coordinator, demo, null);
    }

    /** 定时扫描只捕获一次源码，后续构建只读快照，各安装目录仍独立加锁。 */
    PreviewRuntimeWorkspace captureForScan(Path repository) throws IOException {
        var config = settings.current().config();
        if (!config.isEnabled() || !config.isTrustedBuildEnvironment()) return null;
        return PreviewRuntimeWorkspace.capture(repository, settings.directory().resolve("builds").toString());
    }

    ComponentPreview build(ComponentPreview preview, Path repository, Map<String, String> aliases,
                           PreviewRuntimeCoordinator coordinator, PreviewDemoService demo, PreviewRuntimeWorkspace scan) {
        var engine = settings.current();
        var props = engine.config();
        var worker = new PreviewVendorBundler(props, engine.runner(), engine.installer(),
                coordinator == null ? null : coordinator.forBuild(engine), demo);
        if (!props.isEnabled() || !props.isTrustedBuildEnvironment()) {
            return repository == null ? preview : PreviewRuntimeDetector.enrich(preview, repository);
        }
        Path upload = null;
        try {
            if (repository == null) {
                upload = Files.createTempDirectory("preview-upload-");
                Path file = upload.resolve(preview.entryFile()).normalize();
                if (!file.startsWith(upload) || file.equals(upload)) throw new IOException("单文件路径无效");
                Files.createDirectories(file.getParent());
                Files.writeString(file, preview.files().get(preview.entryFile()));
                Files.writeString(upload.resolve("package.json"), "{\"name\":\"preview-upload\",\"private\":true}");
                repository = upload;
            }
            if (!isReact(preview)) preview = PreviewRuntimeDetector.enrich(preview, repository);
            var packages = dependencies(preview, aliases);
            if (PreviewRuntimeDetector.isVue2(preview)) packages.remove("@vue/composition-api");
            if (props.getRegistry().isBlank() && !packages.isEmpty()) {
                throw new IOException("尚未配置内网 npm 镜像，请管理员在预览设置中配置");
            }
            Path cache = settings.directory().resolve("builds");
            var original = PreviewRepositoryLayout.resolve(repository, preview.entryFile());
            // sourceKey 已包含原仓库身份。随机快照目录不能进入缓存键。
            String mode = "v5:" + engine.options() + props.isStrictLockfile()
                    + original.repository().relativize(original.packageDirectory()) + ":" + isReact(preview);
            String key = mode + (engine.options().onDemand() && !props.isStrictLockfile() ? packages : "");
            String entry = preview.entryFile();
            boolean react = isReact(preview);
            try (var single = scan == null ? PreviewRuntimeWorkspace.capture(repository, cache.toString()) : null;
                 var lease = (scan == null ? single : scan).select(key, copy ->
                         prepare(PreviewRepositoryLayout.resolve(copy, entry), packages, engine, react))) {
                return worker.enrich(preview, lease.repository(), aliases);
            }
        } catch (IOException | RuntimeException ex) {
            String detail = PreviewBuildDiagnostics.redact(ex.getMessage());
            LoggerFactory.getLogger(getClass()).warn("预览副本准备失败，入口={}，原因={}", preview.entryFile(), detail);
            List<String> notes = new ArrayList<>(preview.warnings());
            notes.add("预览构建失败：" + detail);
            var failed = new ComponentPreview(preview.entryFile(), preview.files(), preview.defaultSlot(), notes);
            return repository != null && !isReact(preview) ? PreviewRuntimeDetector.enrich(failed, repository) : failed;
        } finally {
            if (upload != null) PreviewDependencyInstaller.deleteQuietly(upload);
        }
    }

    static boolean isReact(ComponentPreview preview) {
        return preview.entryFile().toLowerCase(Locale.ROOT).matches(".+\\.(jsx|tsx)");
    }

    /** 从运行导入提取直接依赖，排除 Vue 沙箱已有的包和类型声明。 */
    static Set<String> dependencies(ComponentPreview preview, Map<String,String> aliases) {
        Set<String> names = new TreeSet<>();
        for (String spec : PreviewVendorBundler.collectSpecifiers(preview, aliases)) {
            names.add(RepositoryImportGraph.packageName(spec));
        }
        for (String content : preview.files().values()) {
            var matcher = STYLE_SOURCE.matcher(content);
            while (matcher.find()) {
                String request = matcher.group(1).replaceFirst("^~(?!/)", "");
                if (RepositoryImportGraph.isExternalSpecifier(request) && !RepositoryImportGraph.isAliasSpecifier(aliases, request)) {
                    names.add(RepositoryImportGraph.packageName(request));
                }
            }
        }
        if (isReact(preview)) names.addAll(List.of("react", "react-dom"));
        return names;
    }

    private static void prepare(PreviewRepositoryLayout.Context context, Set<String> names,
                                PreviewBuildSettings.Engine engine, boolean react) throws IOException {
        Path owner = context.packageDirectory();
        Path root = context.installDirectory();
        var props = engine.config();
        ObjectNode manifest = (ObjectNode) PreviewRepositoryLayout.manifest(owner);
        boolean workspace = !owner.equals(root) || manifest.has("workspaces") || Files.exists(root.resolve("pnpm-workspace.yaml"));
        boolean strict = props.isStrictLockfile();
        if (!Files.isRegularFile(root.resolve("package.json")) && !workspace) {
            Files.writeString(root.resolve("package.json"), "{\"private\":true}");
        }
        var plan = PreviewInstallPlan.create(root, props);
        String manager = plan.manager();
        boolean modernYarn = manager.equals("yarn") && !plan.command().contains("--ignore-scripts");
        // 配置、插件和锁文件仅在已隔离的工作副本中处理。
        try (var paths = Files.walk(context.repository())) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                String file = path.getFileName().toString();
                if (REPO_CONFIG.contains(file)) Files.delete(path);
                if (Set.of("package-lock.json", "npm-shrinkwrap.json", "pnpm-lock.yaml", "yarn.lock").contains(file)) {
                    if (!strict) Files.delete(path);
                    else if (file.endsWith(".json")) {
                        // npm 锁中的 funding、homepage 属于说明信息，只有 resolved 用于下载。
                        for (String source : JSON.readTree(path.toFile()).findValuesAsText("resolved")) {
                            checkSources(source, props.getRegistry());
                        }
                    } else checkSources(Files.readString(path), props.getRegistry());
                }
                if (file.equals("pnpm-workspace.yaml") && workspace) checkSources(Files.readString(path), props.getRegistry());
                if (workspace && file.equals("package.json")) checkDependencies(PreviewRepositoryLayout.manifest(path.getParent()), context.repository(), path.getParent(), new HashSet<>(), false);
            }
        }
        boolean minimal = !strict && !workspace && engine.options().onDemand() && manager.equals("npm")
                && !manifest.has("overrides") && !manifest.has("resolutions");
        if (minimal) {
            ObjectNode selected = JSON.createObjectNode();
            for (String name : names) {
                if (!name.matches("(?:@[\\w.-]+/)?[\\w.-]+")) continue;
                String version = "";
                for (String field : List.of("dependencies", "optionalDependencies", "devDependencies", "peerDependencies")) {
                    version = manifest.path(field).path(name).asText("");
                    if (!version.isBlank()) break;
                }
                if (version.isBlank() && react && Set.of("react", "react-dom").contains(name)) {
                    version = manifest.path("dependencies").path("react").asText("^18.3.1");
                }
                if (!version.isBlank()) selected.put(name, version);
            }
            // 第三方组件可能读取 vue/package.json。纯展示组件已知主版本时复用浏览器运行时。
            for (String field : List.of("dependencies", "devDependencies", "peerDependencies")) {
                String vue = manifest.path(field).path("vue").asText("");
                if (!react && !vue.isBlank() && (!names.isEmpty() || !vue.matches("[~^]?[23](?:[.]\\d+){0,2}"))) {
                    selected.put("vue", vue);
                    break;
                }
            }
            manifest.remove(List.of("devDependencies", "peerDependencies", "optionalDependencies", "scripts", "bundleDependencies"));
            manifest.set("dependencies", selected);
        }
        if (modernYarn) Files.writeString(root.resolve(".yarnrc.yml"), "nodeLinker: node-modules\nenableScripts: false\n");
        if (!strict && !manager.equals("npm")) {
            // 原锁文件已移除，仍沿用检测到的包管理器。
            if (manager.equals("yarn")) Files.writeString(root.resolve("yarn.lock"), modernYarn ? "" : "# yarn lockfile v1\n");
            else Files.writeString(root.resolve("pnpm-lock.yaml"), "");
        }
        checkDependencies(manifest, context.repository(), owner, new HashSet<>(), minimal);
        if (!strict && !workspace) JSON.writeValue(owner.resolve("package.json").toFile(), manifest);
        if (!strict && manager.equals("npm") && engine.options().legacyPeerDeps()) {
            Files.writeString(root.resolve(".npmrc"), "legacy-peer-deps=true\n");
        }
    }

    private static void checkDependencies(JsonNode manifest, Path repo, Path owner, Set<Path> visited, boolean minimal) throws IOException {
        if (!visited.add(owner)) return;
        if (visited.size() > 128) throw new IOException("本地依赖链超过预览限制");
        for (String key : List.of("dependencies", "devDependencies", "peerDependencies", "optionalDependencies", "resolutions", "overrides")) {
            var values = manifest.path(key);
            for (JsonNode item : values) {
                String version = item.asText("").trim();
                if (version.startsWith("file:") || version.startsWith("link:")) {
                    Path local = owner.resolve(version.substring(5)).normalize();
                    if (!local.startsWith(repo) || version.contains("%") || version.contains("\\")) {
                        throw new IOException("本地依赖指向预览副本外部或路径无效");
                    }
                    if (Files.isDirectory(local) && !visited.contains(local)) {
                        var nested = (ObjectNode) PreviewRepositoryLayout.manifest(local);
                        // npm 还会解析 file: 包的开发依赖。按需模式仅在隔离副本中剔除它们。
                        if (minimal && nested.remove("devDependencies") != null) {
                            JSON.writeValue(local.resolve("package.json").toFile(), nested);
                        }
                        checkDependencies(nested, repo, local, visited, minimal);
                    }
                } else if (item.isObject()) {
                    checkSources(item.toString(), "");
                } else if (version.startsWith("npm:") && !version.matches("npm:(?:@[\\w.-]+/)?[\\w.-]+(?:@[^:/\\\\]+)?")) {
                    throw new IOException("npm 别名必须引用内网源可解析的包名");
                } else if (!version.startsWith("workspace:") && !version.startsWith("npm:")
                        && (version.contains("/") || version.contains(":") || version.contains("\\"))) {
                    throw new IOException("发现直接下载依赖，请改用内网 npm 包版本或仓库内的 file 依赖");
                }
            }
        }
    }

    private static void checkSources(String text, String mirror) throws IOException {
        var matcher = java.util.regex.Pattern.compile("(?i)(?:https?|git|ssh)://[^\\s\"'<>]+").matcher(text);
        while (matcher.find()) {
            String url = matcher.group();
            if (mirror.isBlank() || !url.startsWith(mirror)) throw new IOException("锁文件或工作区含镜像外的下载地址，已停止安装");
        }
    }
}
