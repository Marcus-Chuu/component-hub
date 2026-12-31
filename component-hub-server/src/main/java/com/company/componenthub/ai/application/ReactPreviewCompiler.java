package com.company.componenthub.ai.application;

import com.company.componenthub.component.dto.CatalogDtos.ComponentPreview;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** 使用源项目的 React 和 ReactDOM 构建独立入口。Node 只编译，组件在浏览器 iframe 执行。 */
record ReactPreviewCompiler(PreviewBundleProperties config, PreviewCommandRunner runner, PreviewDependencyInstaller installer) {
    private static final ObjectMapper JSON = new ObjectMapper();

    ComponentPreview build(ComponentPreview source, Path repo, Map<String,String> aliases, PreviewRuntimeContext runtime) {
        List<String> notes = new ArrayList<>(source.warnings());
        Path temp = null;
        try {
            if (!config.isEnabled() || !config.isTrustedBuildEnvironment()) throw new IOException("请运维启用受信任的隔离预览构建");
            var context = PreviewRepositoryLayout.resolve(repo, source.entryFile());
            var errors = installer.ensure(context.installDirectory(), runtime);
            if (!errors.isEmpty()) throw new IOException(errors.getFirst());
            temp = Files.createTempDirectory("component-hub-react-");
            for (String tool : List.of("react-compiler.cjs", "style-compiler.cjs")) {
                try (var stream = getClass().getResourceAsStream("/preview/" + tool)) {
                    if (stream == null) throw new IOException("缺少编译器 " + tool);
                    Files.copy(stream, temp.resolve(tool));
                }
            }
            Path input = temp.resolve("input.json"), output = temp.resolve("result.json"), stderr = temp.resolve("errors.log");
            JSON.writeValue(input.toFile(), Map.of("repository", repo.toRealPath().toString(), "entry", source.entryFile(),
                    "owner", context.packageDirectory().toString(), "toolDirectory", config.resolvedStyleToolDirectory(),
                    "aliases", aliases, "additionalData", config.getStyleAdditionalData(), "maxBytes", config.getMaxTotalBytes()));
            var command = List.of(runtime == null ? config.getNodeExecutable() : runtime.nodeExecutable(), temp.resolve("react-compiler.cjs").toString());
            int status = runner.run(command, repo, input, output, stderr, config.getTimeout(), runtime);
            String detail = PreviewBuildDiagnostics.read(stderr);
            Path log = PreviewBuildDiagnostics.persist(config, repo, "react", command, "exit=" + status, source.entryFile(), detail);
            if (status != 0) throw new IOException(PreviewBuildDiagnostics.summary(detail) + "，构建日志 " + log);
            if (Files.size(output) > config.getMaxTotalBytes() * 6) throw new IOException("React 构建输出超过大小限制");
            var result = JSON.readTree(output.toFile());
            if (!result.path("js").isTextual() || result.path("js").asText().isBlank()) throw new IOException("构建未产生有效脚本");
            Map<String,String> files = new LinkedHashMap<>(source.files());
            files.put("__preview_react__.js", result.get("js").asText());
            files.put("__preview_react__.css", result.path("css").asText(""));
            files.put(PreviewRuntimeDetector.FILE, "{\"framework\":\"react\"}");
            long bytes = files.entrySet().stream().mapToLong(e -> (e.getKey()+e.getValue()).getBytes(java.nio.charset.StandardCharsets.UTF_8).length).sum();
            if (bytes > Math.min(4L*1024*1024, config.getMaxTotalBytes())) throw new IOException("React 源码和构建产物超过预览包上限");
            notes.removeIf(note -> note.startsWith(PreviewAssembler.SANDBOX_WARNING_PREFIX));
            return new ComponentPreview(source.entryFile(), files, source.defaultSlot(), notes);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            notes.add("React 构建被中断");
        } catch (IOException | RuntimeException error) {
            notes.add("React 构建失败：" + PreviewBuildDiagnostics.redact(error.getMessage()));
        } finally {
            if (temp != null) PreviewDependencyInstaller.deleteQuietly(temp);
        }
        return new ComponentPreview(source.entryFile(), source.files(), source.defaultSlot(), notes);
    }
}
