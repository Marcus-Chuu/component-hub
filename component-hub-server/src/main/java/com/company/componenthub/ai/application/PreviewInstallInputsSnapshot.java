package com.company.componenthub.ai.application;

import org.eclipse.jgit.storage.file.FileRepositoryBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** Preserve source install inputs while allowing non-frozen resolution in an app-owned build cache. */
final class PreviewInstallInputsSnapshot {
    private static final String[] INPUTS = { "package.json", "package-lock.json", "npm-shrinkwrap.json", "yarn.lock", "pnpm-lock.yaml" };
    private final Path directory;
    private final String commit;
    private final Map<String, byte[]> original = new LinkedHashMap<>();

    private PreviewInstallInputsSnapshot(Path directory, String commit) { this.directory = directory; this.commit = commit; }

    static PreviewInstallInputsSnapshot capture(Path root, Path workspace) throws IOException {
        Path directory = Files.createDirectory(workspace.resolve("original-install-inputs"));
        var snapshot = new PreviewInstallInputsSnapshot(directory, commit(root));
        for (String name : INPUTS) {
            Path file = root.resolve(name);
            checkRegular(file);
            if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.size(file) > 16 * 1024 * 1024) throw new IOException("依赖配置超过 16MB：" + name);
                byte[] content = Files.readAllBytes(file);
                snapshot.original.put(name, content);
                Files.write(directory.resolve(name), content);
            } else snapshot.original.put(name, null);
        }
        return snapshot;
    }

    void restore(Path root) throws IOException {
        if (!commit.equals(commit(root))) throw new IOException("安装期间仓库提交发生变化，拒绝覆盖文件；原始依赖文件保留在 " + directory);
        // Validate every destination before restoring any file; never follow a newly planted link.
        for (String name : INPUTS) checkRegular(root.resolve(name));
        for (var item : original.entrySet()) {
            Path file = root.resolve(item.getKey());
            boolean exists = Files.exists(file, LinkOption.NOFOLLOW_LINKS);
            if (item.getValue() == null) {
                if (exists) {
                    // Keep generated locks in the temporary diagnostics area until cleanup.
                    Files.copy(file, directory.resolve("generated-" + item.getKey()));
                    Files.delete(file);
                }
            } else if (!exists || Files.size(file) != item.getValue().length || !Arrays.equals(item.getValue(), Files.readAllBytes(file))) {
                if (exists) Files.copy(file, directory.resolve("generated-" + item.getKey()), StandardCopyOption.REPLACE_EXISTING);
                Files.copy(directory.resolve(item.getKey()), file, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static void checkRegular(Path file) throws IOException {
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("预览安装输入必须为普通文件，禁止跟随锁文件链接：" + file.getFileName());
        }
    }

    private static String commit(Path root) throws IOException {
        var builder = new FileRepositoryBuilder().findGitDir(root.toFile());
        if (builder.getGitDir() == null) return "";
        try (var repository = builder.build()) {
            var head = repository.resolve("HEAD");
            return head == null ? "" : head.name();
        }
    }
}
