package com.company.componenthub.ai.application;

import com.company.componenthub.component.dto.CatalogDtos;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.regex.Pattern;

/** Runtime metadata lives in filesJson, so old databases need no schema migration. */
final class PreviewRuntimeDetector {
    static final String FILE = "__preview_runtime__.json";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern VERSION = Pattern.compile("^(?:npm:vue@)?[~^=\\s]*([23])(?:\\.(?:\\d+|x|\\*)){0,2}(?:-[\\w.-]+)?$");

    static CatalogDtos.ComponentPreview enrich(CatalogDtos.ComponentPreview preview, Path repository) {
        if (preview == null || repository == null) return preview;
        var files = new LinkedHashMap<>(preview.files());
        var warnings = new ArrayList<>(preview.warnings());
        warnings.removeIf(item -> item.startsWith("无法确定仓库 Vue 主版本（"));
        int major = 3;
        String declaration = "";
        try {
            var context = PreviewRepositoryLayout.resolve(repository, preview.entryFile());
            // The entry package wins; only fall back to its owning workspace, not an unrelated parent.
            for (Path directory : new Path[] { context.packageDirectory(), context.installDirectory() }) {
                JsonNode manifest = PreviewRepositoryLayout.manifest(directory);
                for (String field : new String[] { "dependencies", "devDependencies", "peerDependencies" }) {
                    declaration = manifest.path(field).path("vue").asText("").trim();
                    if (!declaration.isEmpty()) break;
                }
                if (!declaration.isEmpty()) break;
            }
            var match = VERSION.matcher(declaration);
            if (match.matches()) {
                major = Integer.parseInt(match.group(1));
            } else if (declaration.matches(">=\\s*2(?:\\.\\d+){0,2}\\s+<\\s*3(?:\\.0){0,2}")) {
                major = 2;
            } else if (declaration.matches(">=\\s*3(?:\\.\\d+){0,2}\\s+<\\s*4(?:\\.0){0,2}")) {
                major = 3;
            } else if (!declaration.isEmpty()) {
                major = installedMajor(context);
                if (major == 0) warnings.add("无法确定仓库 Vue 主版本（" + declaration + "），请明确声明 Vue 2 或 Vue 3 后重新解析。");
            } else {
                int installed = installedMajor(context);
                if (installed != 0) major = installed;
                else return preview; // Legacy/unversioned bundles retain the existing Vue 3 default.
            }
            files.put(FILE, JSON.writeValueAsString(java.util.Map.of("vueMajor", major, "vueVersion", declaration)));
        } catch (IOException | RuntimeException exception) {
            warnings.add("预览运行时识别失败：" + exception.getMessage());
            files.put(FILE, "{\"vueMajor\":0}");
        }
        return new CatalogDtos.ComponentPreview(preview.entryFile(), files, preview.defaultSlot(), warnings);
    }

    /** 已确定使用 Vue 2 沙箱时才由其内置的 Vue 2.7 提供组合式 API。 */
    static boolean isVue2(CatalogDtos.ComponentPreview preview) {
        String metadata = preview.files().get(FILE);
        if (metadata == null) return false;
        try {
            return JSON.readTree(metadata).path("vueMajor").asInt() == 2;
        } catch (IOException ignored) {
            return false;
        }
    }

    private static int installedMajor(PreviewRepositoryLayout.Context context) throws IOException {
        for (Path cursor = context.packageDirectory(); cursor != null && cursor.startsWith(context.repository()); cursor = cursor.getParent()) {
            Path manifest = cursor.resolve("node_modules/vue/package.json");
            if (!Files.isRegularFile(manifest)) continue;
            if (!manifest.toRealPath().startsWith(context.repository())) throw new IOException("Vue 依赖链接超出仓库");
            var match = VERSION.matcher(PreviewRepositoryLayout.manifest(manifest.getParent()).path("version").asText());
            return match.find() ? Integer.parseInt(match.group(1)) : 0;
        }
        return 0;
    }
}
