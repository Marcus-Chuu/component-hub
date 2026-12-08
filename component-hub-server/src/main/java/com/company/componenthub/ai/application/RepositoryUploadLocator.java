package com.company.componenthub.ai.application;

import com.company.componenthub.common.error.BusinessException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 根据上传组件的文件名和源码定位仓库入口，避免同名 index.vue 被错误选中。 */
final class RepositoryUploadLocator {
    private static final Set<String> EXCLUDED_DIRECTORIES = Set.of(
            ".git", "node_modules", "dist", "build", "target", ".output", ".next", "coverage");
    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024;

    private RepositoryUploadLocator() { }

    static String fileName(String originalName) {
        String value = originalName == null ? "" : originalName.replace('\\', '/');
        return value.substring(value.lastIndexOf('/') + 1);
    }

    static Path locate(Path workTree, String originalName, byte[] uploaded) throws IOException {
        String name = fileName(originalName);
        if (name.isBlank()) throw new BusinessException("AI_ENTRY_404", "上传文件没有有效的文件名");
        String source = normalize(uploaded);
        List<Path> matches = new ArrayList<>();
        // 默认不跟随符号链接，并在遍历时剪枝，避免扫描依赖安装目录及仓库外文件。
        Files.walkFileTree(workTree, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                return !directory.equals(workTree) && EXCLUDED_DIRECTORIES.contains(directory.getFileName().toString())
                        ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path candidate, BasicFileAttributes attributes) throws IOException {
                if (attributes.isRegularFile() && candidate.getFileName().toString().equals(name)
                        && attributes.size() <= MAX_FILE_BYTES
                        && normalize(Files.readAllBytes(candidate)).equals(source)) {
                    matches.add(candidate);
                    if (matches.size() > 1) return FileVisitResult.TERMINATE;
                }
                return FileVisitResult.CONTINUE;
            }
        });
        if (matches.isEmpty()) throw new BusinessException("AI_ENTRY_404",
                "所选分支未找到与上传文件一致的组件，请同步本地文件和仓库分支后重试，或切换单文件上传");
        if (matches.size() > 1) throw new BusinessException("AI_ENTRY_AMBIGUOUS",
                "仓库存在多个同名且内容相同的组件，无法唯一定位，请切换单文件上传");
        return matches.getFirst();
    }

    private static String normalize(byte[] content) {
        String value = new String(content, StandardCharsets.UTF_8).replace("\r\n", "\n").replace('\r', '\n');
        return value.startsWith("\uFEFF") ? value.substring(1) : value;
    }
}
