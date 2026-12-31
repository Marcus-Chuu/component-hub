package com.company.componenthub.ai.application;

import com.company.componenthub.component.dto.CatalogDtos;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Compile repository styles to CSS before the browser SFC loader sees them. */
final class PreviewStyleCompiler {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern STYLE = Pattern.compile("(?is)<style\\b[^>]*(?:\\blang\\s*=|\\bsrc\\s*=)");
    private final PreviewBundleProperties properties;
    private final PreviewCommandRunner runner;
    private final PreviewDependencyInstaller installer;

    PreviewStyleCompiler(PreviewBundleProperties properties, PreviewCommandRunner runner, PreviewDependencyInstaller installer) {
        this.properties = properties;
        this.runner = runner;
        this.installer = installer;
    }

    CatalogDtos.ComponentPreview enrich(CatalogDtos.ComponentPreview preview, Path repository, Map<String, String> aliases) {
        return enrich(preview, repository, aliases, new LinkedHashMap<>());
    }

    CatalogDtos.ComponentPreview enrich(CatalogDtos.ComponentPreview preview, Path repository, Map<String, String> aliases,
                                       Map<Path, List<String>> installations) {
        return enrich(preview, repository, aliases, installations, null);
    }

    CatalogDtos.ComponentPreview enrich(CatalogDtos.ComponentPreview preview, Path repository, Map<String, String> aliases,
                                       Map<Path, List<String>> installations, PreviewRuntimeContext runtime) {
        if (preview == null || repository == null) return preview;
        var candidates = preview.files().entrySet().stream().filter(entry -> needsCompilation(entry.getKey(), entry.getValue())).toList();
        if (candidates.isEmpty()) return preview;
        var warnings = new ArrayList<>(preview.warnings());
        if (!properties.isEnabled() || !properties.isTrustedBuildEnvironment()) {
            warnings.add("预处理样式未编译：服务端样式编译需启用受信任的隔离构建环境；浏览器将跳过未编译样式，组件逻辑仍可预览。");
            return new CatalogDtos.ComponentPreview(preview.entryFile(), preview.files(), preview.defaultSlot(), warnings);
        }
        Path workspace = null;
        boolean archived = false;
        List<String> command = List.of();
        String status = "启动失败";
        try {
            var jobs = new ArrayList<Map<String, String>>();
            for (var entry : candidates) {
                var context = PreviewRepositoryLayout.resolve(repository, entry.getKey());
                boolean localCompiler = !properties.resolvedStyleToolDirectory().isBlank();
                var notes = !properties.isInstallDependencies() && localCompiler ? List.<String>of()
                        : installations.computeIfAbsent(context.installDirectory(), directory -> installer.ensure(directory, runtime));
                notes.forEach(note -> { if (!warnings.contains(note)) warnings.add(note); });
                if (notes.isEmpty() || localCompiler) jobs.add(Map.of("key", entry.getKey(), "source", entry.getValue(), "packageDirectory", context.packageDirectory().toString()));
            }
            if (jobs.isEmpty()) return new CatalogDtos.ComponentPreview(preview.entryFile(), preview.files(), preview.defaultSlot(), warnings);
            workspace = Files.createTempDirectory("component-hub-preview-style-");
            Path script = workspace.resolve("style-compiler.cjs");
            try (var resource = PreviewStyleCompiler.class.getResourceAsStream("/preview/style-compiler.cjs")) {
                if (resource == null) throw new IOException("缺少内置样式编译脚本");
                Files.copy(resource, script);
            }
            Path input = workspace.resolve("input.json");
            Files.writeString(input, JSON.writeValueAsString(Map.of("repository", repository.toRealPath().toString(), "jobs", jobs,
                    "toolDirectory", properties.resolvedStyleToolDirectory(),
                    "aliases", aliases, "additionalData", properties.getStyleAdditionalData(), "maxBytes", properties.getMaxTotalBytes())), StandardCharsets.UTF_8);
            command = List.of(runtime == null ? properties.getNodeExecutable() : runtime.nodeExecutable(), script.toString());
            int exit = runner.run(command, repository, input, workspace.resolve("result.json"), workspace.resolve("style.err"), properties.getTimeout(), runtime);
            status = "exit=" + exit;
            Path log = PreviewBuildDiagnostics.persist(properties, repository, "styles", command, status,
                    "处理样式文件数：" + jobs.size(), PreviewBuildDiagnostics.read(workspace.resolve("style.err")));
            archived = true;
            if (exit != 0) throw new IOException(PreviewBuildDiagnostics.summary(PreviewBuildDiagnostics.read(workspace.resolve("style.err"))) + "；日志：" + log);
            Path output = workspace.resolve("result.json");
            if (Files.size(output) > properties.getMaxTotalBytes() * 6) throw new IOException("样式编译输出超出大小限制");
            var result = JSON.readTree(Files.readString(output));
            if (result == null || !result.path("files").isObject() || !result.path("warnings").isArray()) throw new IOException("非法样式编译输出格式");
            var files = new LinkedHashMap<>(preview.files());
            result.path("warnings").forEach(item -> warnings.add(PreviewBuildDiagnostics.redact(item.asText())));
            var compiled = result.path("files").fields();
            while (compiled.hasNext()) {
                var item = compiled.next();
                // The script may only replace submitted files, never add arbitrary paths to the bundle.
                if (jobs.stream().noneMatch(job -> job.get("key").equals(item.getKey())) || !item.getValue().isTextual()) throw new IOException("非法样式编译产物");
                var candidate = new LinkedHashMap<>(files);
                candidate.put(item.getKey(), item.getValue().asText());
                long size = candidate.entrySet().stream().mapToLong(file -> (file.getKey() + file.getValue()).getBytes(StandardCharsets.UTF_8).length).sum();
                if (size > properties.getMaxTotalBytes()) warnings.add(item.getKey() + "（编译后的样式超出预览包大小限制，浏览器将跳过未编译样式）");
                else files = candidate;
            }
            return new CatalogDtos.ComponentPreview(preview.entryFile(), files, preview.defaultSlot(), warnings);
        } catch (InterruptedException exception) {
            status = "样式编译被中断";
            Thread.currentThread().interrupt();
            warnings.add("样式编译被中断，浏览器将跳过未编译样式。");
        } catch (IOException | RuntimeException exception) {
            status = PreviewBuildDiagnostics.redact(exception.getMessage());
            warnings.add("服务端样式编译失败：" + PreviewBuildDiagnostics.redact(exception.getMessage()) + "；检查 node-executable、style-tool-directory 及编译器依赖，浏览器将跳过未编译样式。");
        } finally {
            if (workspace != null) {
                if (!archived) {
                    try {
                        PreviewBuildDiagnostics.persist(properties, repository, "styles", command, status + "（异常或中断）", "", PreviewBuildDiagnostics.read(workspace.resolve("style.err")));
                        archived = true;
                    } catch (IOException ignored) { /* Keep temporary diagnostics if archiving fails. */ }
                }
                if (archived) {
                    try (var paths = Files.walk(workspace)) {
                        paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> { try { Files.deleteIfExists(path); } catch (IOException ignored) { } });
                    } catch (IOException ignored) { }
                }
            }
        }
        return new CatalogDtos.ComponentPreview(preview.entryFile(), preview.files(), preview.defaultSlot(), warnings);
    }

    static boolean needsCompilation(String key, String source) {
        String lower = key.toLowerCase(Locale.ROOT);
        return lower.endsWith(".scss") || lower.endsWith(".sass") || lower.endsWith(".less") || lower.endsWith(".styl") || lower.endsWith(".stylus")
                || (lower.endsWith(".vue") && STYLE.matcher(source).find());
    }
}
