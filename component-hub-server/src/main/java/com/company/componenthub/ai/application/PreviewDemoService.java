package com.company.componenthub.ai.application;

import com.company.componenthub.ai.model.ModelGateway;
import com.company.componenthub.component.dto.CatalogDtos;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Adds a validated, model-authored usage page without replacing the component's source entry. */
@Component
public class PreviewDemoService {
    static final String DIRECTORY = ".component-hub-preview";
    static final String METADATA = "__preview_demo__.json";
    private static final ObjectMapper JSON = new ObjectMapper().enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final int MAX_SOURCE_BYTES = 48 * 1024;
    private final PreviewDemoProperties properties;
    private final PreviewBundleProperties bundle;
    private final ModelGateway model;
    private final PreviewCommandRunner runner;

    public PreviewDemoService(PreviewDemoProperties properties, PreviewBundleProperties bundle,
                              ModelGateway model, PreviewCommandRunner runner) {
        this.properties = properties;
        this.bundle = bundle;
        this.model = model;
        this.runner = runner;
    }

    CatalogDtos.ComponentPreview enrich(CatalogDtos.ComponentPreview preview, Path sourceRepository,
                                       Path buildRepository, PreviewRuntimeContext runtime) {
        if (preview == null || sourceRepository == null || !properties.isEnabled() || preview.files().containsKey(METADATA)) return preview;
        if (!bundle.isTrustedBuildEnvironment()) return warning(preview, "演示文件生成未启用：需要受信任的预览构建环境。");
        Path temporary = null;
        String phase = "demo-generation";
        try {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            String entry = preview.entryFile();
            if (!safeEntry(entry) || !preview.files().containsKey(entry)) throw new IOException("真实组件入口无效");
            if (preview.files().size() + 2 > 40) throw new IOException("预览文件数没有空间容纳演示文件（上限 40）");
            Path repository = sourceRepository.toRealPath();
            Path build = buildRepository == null ? repository : buildRepository.toRealPath();
            var layout = PreviewRepositoryLayout.resolve(build, entry);
            int major = JSON.readTree(preview.files().getOrDefault(PreviewRuntimeDetector.FILE, "{\"vueMajor\":3}")).path("vueMajor").asInt();
            if (major != 2 && major != 3) throw new IOException("无法确定 Vue 主版本");
            String targetImport = "../" + entry;
            String prompt;
            try (var resource = getClass().getResourceAsStream("/prompt/preview-demo.txt")) {
                if (resource == null) throw new IOException("缺少演示生成提示词");
                prompt = new String(resource.readAllBytes(), StandardCharsets.UTF_8);
            }
            String modelCode = properties.getModel().isBlank() ? model.defaultModelName() : properties.getModel();
            String context = context(preview, layout.packageDirectory(), targetImport, major);
            String raw = model.managesCallLifecycle() ? model.generatePreviewDemo(prompt, context, modelCode)
                    : com.company.componenthub.ai.model.ModelCalls.beforeDeadline(() -> model.generatePreviewDemo(prompt, context, modelCode),
                    System.nanoTime() + properties.getTimeout().toNanos());
            if (raw == null || raw.length() > MAX_SOURCE_BYTES * 8) throw new IOException("模型响应为空或超出大小限制");
            String json = raw.strip();
            if (json.startsWith("```json\n") || json.startsWith("```\n")) {
                int newline = json.indexOf('\n');
                if (!json.endsWith("```")) throw new IOException("模型 JSON 围栏不完整");
                json = json.substring(newline + 1, json.length() - 3).strip();
            }
            var result = JSON.readTree(json);
            if (result == null || !result.isObject() || result.size() != 2 || !result.path("source").isTextual()
                    || !result.path("description").isTextual()) throw new IOException("模型未返回 source/description JSON");
            String source = result.path("source").asText().strip();
            if (source.isBlank() || source.getBytes(StandardCharsets.UTF_8).length > MAX_SOURCE_BYTES) throw new IOException("演示源码为空或超过 48KB");
            String description = result.path("description").asText();
            if (description.length() > 500) description = description.substring(0, 500);
            PreviewBuildDiagnostics.persist(bundle, repository, phase, List.of("generate_preview_demo", modelCode), "GENERATED", entry, "");

            phase = "demo-validation";
            temporary = Files.createTempDirectory("component-hub-demo-validation-");
            Path validator = temporary.resolve("demo-validator.cjs");
            try (var resource = getClass().getResourceAsStream("/preview/demo-validator.cjs")) {
                if (resource == null) throw new IOException("缺少演示校验脚本");
                Files.copy(resource, validator);
            }
            Path input = temporary.resolve("input.json");
            String toolDirectory = bundle.resolvedStyleToolDirectory();
            Files.writeString(input, JSON.writeValueAsString(Map.of("source", source, "targetImport", targetImport,
                    "toolDirectory", toolDirectory, "packageDirectory", layout.packageDirectory().toString())), StandardCharsets.UTF_8);
            List<String> command = List.of(runtime == null ? bundle.getNodeExecutable() : runtime.nodeExecutable(), validator.toString());
            int exit = runner.run(command, build, input, temporary.resolve("output.json"), temporary.resolve("error.log"), properties.getValidationTimeout(), runtime);
            String error = PreviewBuildDiagnostics.read(temporary.resolve("error.log"));
            Path log = PreviewBuildDiagnostics.persist(bundle, repository, phase, command, "exit=" + exit, "", error);
            if (exit != 0) throw new IOException(PreviewBuildDiagnostics.summary(error) + "；日志：" + log);
            if (!Files.isRegularFile(temporary.resolve("output.json")) || Files.size(temporary.resolve("output.json")) > 1024
                    || !JSON.readTree(Files.readString(temporary.resolve("output.json"))).path("valid").asBoolean()) throw new IOException("演示校验未返回通过结果");

            String name = PreviewRuntimeWorkspace.hash(entry + "\n" + source) + ".vue";
            String demoEntry = DIRECTORY + "/" + name;
            var files = new LinkedHashMap<>(preview.files());
            if (files.containsKey(demoEntry)) throw new IOException("演示文件路径与源码冲突");
            files.put(demoEntry, source);
            files.put(METADATA, JSON.writeValueAsString(Map.of("entryFile", demoEntry, "componentEntry", entry,
                    "generatedBy", "MODEL", "description", description)));
            long bytes = files.entrySet().stream().mapToLong(e -> (e.getKey() + e.getValue()).getBytes(StandardCharsets.UTF_8).length).sum();
            if (bytes > Math.min(bundle.getMaxTotalBytes(), 4L * 1024 * 1024)) throw new IOException("加入演示文件后超过预览包大小上限");
            writeGenerated(repository, name, source);
            return new CatalogDtos.ComponentPreview(entry, files, preview.defaultSlot(), preview.warnings());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return warning(preview, "演示文件生成被中断，使用原组件预览。");
        } catch (Exception exception) {
            String message = exception instanceof java.util.concurrent.TimeoutException
                    ? "模型生成超过 " + properties.getTimeout().toMillis() + "ms 时限"
                    : PreviewBuildDiagnostics.summary(exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage());
            try { PreviewBuildDiagnostics.persist(bundle, sourceRepository, phase, List.of("generate_preview_demo"), "FAILED", "", message); }
            catch (IOException ignored) { /* Preserve original preview even when diagnostics are unavailable. */ }
            return warning(preview, "演示文件生成或校验失败，使用原组件预览：" + message);
        } finally {
            if (temporary != null) PreviewDependencyInstaller.deleteQuietly(temporary);
        }
    }

    private String context(CatalogDtos.ComponentPreview preview, Path packageDirectory, String targetImport, int major) throws IOException {
        var sources = new LinkedHashMap<String, String>();
        // Entry first, then local dependencies. Exclude vendored code and platform metadata.
        sources.put(preview.entryFile(), bounded(preview.files().get(preview.entryFile()), 32 * 1024));
        int remaining = 96 * 1024 - sources.get(preview.entryFile()).length();
        for (var file : preview.files().entrySet()) {
            if (remaining <= 0) break;
            if (file.getKey().equals(preview.entryFile()) || file.getKey().startsWith("__") || file.getKey().startsWith(DIRECTORY)
                    || !file.getKey().matches(".*\\.(vue|js|ts|json)$")) continue;
            String content = bounded(file.getValue(), Math.min(16 * 1024, remaining));
            sources.put(file.getKey(), content);
            remaining -= content.length();
        }
        var manifest = PreviewRepositoryLayout.manifest(packageDirectory);
        return JSON.writeValueAsString(Map.of("componentEntry", preview.entryFile(), "targetImport", targetImport, "vueMajor", major,
                "dependencies", manifest.path("dependencies"), "peerDependencies", manifest.path("peerDependencies"), "sources", sources));
    }

    private static String bounded(String text, int max) { return text.length() <= max ? text : text.substring(0, max) + "\n/* 上下文已截断 */"; }

    static boolean safeEntry(String entry) {
        if (entry == null || !entry.endsWith(".vue") || entry.startsWith("/") || entry.contains("\\") || entry.contains(":")) return false;
        for (String part : entry.split("/", -1)) if (part.isBlank() || part.equals(".") || part.equals("..") || part.equals(DIRECTORY)) return false;
        return true;
    }

    static void writeGenerated(Path repository, String name, String source) throws IOException {
        Path root = repository.toRealPath();
        Path directory = root.resolve(DIRECTORY);
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            try { Files.createDirectory(directory); } catch (java.nio.file.FileAlreadyExistsException ignored) { }
        }
        if (Files.isSymbolicLink(directory) || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
                || !directory.toRealPath().equals(directory)) throw new IOException("演示目录必须位于仓库内且不能是链接");
        if (!name.matches("[a-f0-9]{64}\\.vue")) throw new IOException("非法演示文件名");
        Path target = directory.resolve(name);
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) || Files.size(target) > MAX_SOURCE_BYTES || !Files.readString(target).equals(source)) {
                throw new IOException("演示文件已存在且内容冲突，未覆盖");
            }
            return;
        }
        Path staging = Files.createTempFile(directory, "demo-", ".tmp");
        try {
            Files.writeString(staging, source, StandardCharsets.UTF_8);
            try { Files.move(staging, target); }
            catch (java.nio.file.FileAlreadyExistsException exception) {
                if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) || Files.size(target) > MAX_SOURCE_BYTES || !Files.readString(target).equals(source)) throw exception;
            }
        } finally { Files.deleteIfExists(staging); }
    }

    private static CatalogDtos.ComponentPreview warning(CatalogDtos.ComponentPreview preview, String warning) {
        var warnings = new ArrayList<>(preview.warnings());
        warnings.add(warning);
        return new CatalogDtos.ComponentPreview(preview.entryFile(), preview.files(), preview.defaultSlot(), warnings);
    }
}
