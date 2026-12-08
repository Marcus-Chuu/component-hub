package com.company.componenthub.ai.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Locate the owning package and workspace without escaping the checked-out repository. */
final class PreviewRepositoryLayout {
    private static final ObjectMapper JSON = new ObjectMapper();
    record Context(Path repository, Path packageDirectory, Path installDirectory) { }

    static JsonNode manifest(Path directory) throws IOException {
        Path path = directory.resolve("package.json");
        if (!Files.isRegularFile(path)) return JSON.createObjectNode();
        if (Files.size(path) > 1024 * 1024) throw new IOException("package.json 超过 1MB：" + directory);
        try {
            JsonNode node = JSON.readTree(Files.readString(path));
            if (node == null || !node.isObject()) throw new IOException("package.json 必须是 JSON 对象：" + directory);
            return node;
        } catch (IOException exception) {
            throw new IOException("package.json 无法解析：" + directory, exception);
        }
    }

    static Context resolve(Path repository, String source) throws IOException {
        Path root = repository.toRealPath();
        Path entry = root.resolve(source == null ? "" : source.replace('\\', '/')).normalize();
        if (!entry.startsWith(root)) throw new IOException("组件入口超出仓库目录");
        if (Files.exists(entry) && !entry.toRealPath().startsWith(root)) throw new IOException("组件入口链接超出仓库");
        Path nearest = null;
        Path start = Files.isDirectory(entry) ? entry : entry.getParent();
        for (Path cursor = start; cursor != null && cursor.startsWith(root); cursor = cursor.getParent()) {
            if (Files.exists(cursor) && !cursor.toRealPath().startsWith(root)) throw new IOException("组件目录链接超出仓库");
            if (Files.isRegularFile(cursor.resolve("package.json"))) {
                if (!cursor.resolve("package.json").toRealPath().startsWith(root)) throw new IOException("package.json 链接超出仓库");
                if (nearest == null) nearest = cursor;
            }
        }
        if (nearest == null) return new Context(root, root, root);
        Path install = nearest;
        // A workspace root, rather than an unrelated ancestor package, owns the installation.
        for (Path cursor = nearest.getParent(); cursor != null && cursor.startsWith(root); cursor = cursor.getParent()) {
            if (workspaceContains(cursor, nearest)) install = cursor;
        }
        return new Context(root, nearest, install);
    }

    private static boolean workspaceContains(Path directory, Path child) throws IOException {
        List<String> patterns = new ArrayList<>();
        JsonNode workspaces = manifest(directory).path("workspaces");
        if (workspaces.isObject()) workspaces = workspaces.path("packages");
        if (workspaces.isArray()) workspaces.forEach(item -> patterns.add(item.asText()));
        Path yaml = directory.resolve("pnpm-workspace.yaml");
        if (Files.isRegularFile(yaml)) {
            if (!yaml.toRealPath().startsWith(directory.toRealPath())) throw new IOException("workspace 配置链接超出目录");
            if (Files.size(yaml) > 1024 * 1024) throw new IOException("pnpm-workspace.yaml 超过 1MB");
            try {
                Object loaded = new Yaml(new SafeConstructor(new LoaderOptions())).load(Files.readString(yaml));
                if (loaded instanceof Map<?, ?> map && map.get("packages") instanceof List<?> packages) {
                    packages.forEach(item -> patterns.add(String.valueOf(item)));
                }
            } catch (RuntimeException exception) {
                throw new IOException("pnpm-workspace.yaml 无法解析", exception);
            }
        }
        Path relative = directory.relativize(child);
        boolean included = patterns.stream().filter(pattern -> !pattern.startsWith("!"))
                .anyMatch(pattern -> matches(relative, pattern));
        boolean excluded = patterns.stream().filter(pattern -> pattern.startsWith("!"))
                .anyMatch(pattern -> matches(relative, pattern.substring(1)));
        return included && !excluded;
    }

    private static boolean matches(Path relative, String pattern) {
        try {
            String normalized = pattern.replaceFirst("^\\./", "").replaceAll("/+$", "");
            return relative.getFileSystem().getPathMatcher("glob:" + normalized)
                    .matches(relative);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("不支持的 workspace 匹配规则：" + pattern, exception);
        }
    }
}
