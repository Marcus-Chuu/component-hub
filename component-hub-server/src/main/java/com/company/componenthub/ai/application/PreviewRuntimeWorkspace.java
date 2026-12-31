package com.company.componenthub.ai.application;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/** A stable source snapshot plus a separate, process-locked dependency directory per runtime. */
final class PreviewRuntimeWorkspace implements AutoCloseable {
    // Committed dist/build files can be the entry points of local workspace packages.
    private static final Set<String> EXCLUDED = Set.of(".git", ".svn", ".hg", "node_modules", ".component-hub-preview");
    private final Path cache;
    private final Path snapshot;
    private final String sourceKey;

    private PreviewRuntimeWorkspace(Path cache, Path snapshot, String sourceKey) {
        this.cache = cache;
        this.snapshot = snapshot;
        this.sourceKey = sourceKey;
    }

    static PreviewRuntimeWorkspace capture(Path repository, String directory) throws IOException {
        Path source = repository.toRealPath();
        Path cache = Path.of(directory).toAbsolutePath().normalize();
        if (cache.startsWith(source) || source.startsWith(cache)) throw new IOException("运行环境缓存与源仓库目录必须相互独立");
        Files.createDirectories(cache);
        cache = cache.toRealPath();
        if (cache.startsWith(source) || source.startsWith(cache)) throw new IOException("运行环境缓存与源仓库目录必须相互独立");
        Path snapshot = Files.createTempDirectory(cache, "snapshot-");
        try {
            String before = copyAndHash(source, snapshot);
            String after = copyAndHash(source, null);
            if (!before.equals(after)) throw new IOException("捕获预览快照时仓库发生变化，请重新解析");
            return new PreviewRuntimeWorkspace(cache, snapshot, hash(source + "\n" + before));
        } catch (IOException | RuntimeException exception) {
            PreviewDependencyInstaller.deleteQuietly(snapshot);
            throw exception;
        }
    }

    Path snapshot() { return snapshot; }

    PreviewRuntimeContext preferred(List<PreviewRuntimeContext> available, String choiceKey) throws IOException {
        Path file = cache.resolve(sourceKey + "-" + choiceKey + ".runtime");
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > 256) return null;
        List<String> choice = Files.readAllLines(file);
        if (choice.size() != 2) return null;
        return available.stream().filter(runtime -> runtime.profileId().equals(choice.getFirst())
                && hash(runtime.fingerprint()).equals(choice.getLast())).findFirst().orElse(null);
    }

    void remember(PreviewRuntimeContext runtime, String choiceKey) throws IOException {
        Path target = cache.resolve(sourceKey + "-" + choiceKey + ".runtime");
        Path temporary = Files.createTempFile(cache, "choice-", ".tmp");
        try {
            Files.writeString(temporary, runtime.profileId() + "\n" + hash(runtime.fingerprint()));
            try {
                Files.move(temporary, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException exception) {
                Files.move(temporary, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } finally { Files.deleteIfExists(temporary); }
    }

    Lease select(PreviewRuntimeContext runtime) throws IOException {
        return select(runtime.fingerprint());
    }

    @FunctionalInterface
    interface Initializer { void prepare(Path copy) throws IOException; }

    private Lease select(String fingerprint) throws IOException {
        return select(fingerprint, copy -> {});
    }

    /** 准备成功才发布可复用的工作目录，失败后不留下被部分修改的清单或锁文件。 */
    Lease select(String fingerprint, Initializer initializer) throws IOException {
        String key = hash(sourceKey + "-" + fingerprint);
        Path lockDirectory = Files.createDirectories(cache.resolve("locks"));
        Path lockFile = lockDirectory.resolve(key + ".lock");
        if (Files.isSymbolicLink(lockDirectory) || Files.isSymbolicLink(lockFile)) throw new IOException("运行环境锁目录不能为链接");
        FileChannel channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock = null;
        try {
            try { lock = channel.tryLock(); }
            catch (java.nio.channels.OverlappingFileLockException exception) { throw new IOException("相同预览构建正在运行，请稍后重试", exception); }
            if (lock == null) throw new IOException("相同预览构建正在运行，请稍后重试");
            Path target = cache.resolve(key);
            if (Files.isSymbolicLink(target)) throw new IOException("运行环境工作区不能为链接");
            Path repository = target.resolve("repository");
            if (!Files.isDirectory(repository, LinkOption.NOFOLLOW_LINKS)) {
                Path staging = Files.createTempDirectory(cache, "prepare-");
                try {
                    copyAndHash(snapshot, Files.createDirectory(staging.resolve("repository")));
                    initializer.prepare(staging.resolve("repository"));
                    Files.move(staging, target);
                } finally { if (Files.exists(staging)) PreviewDependencyInstaller.deleteQuietly(staging); }
            }
            if (!repository.toRealPath().startsWith(cache)) throw new IOException("运行环境工作区超出缓存目录");
            return new Lease(repository, channel, lock);
        } catch (IOException | RuntimeException exception) {
            if (lock != null) lock.close();
            channel.close();
            throw exception;
        }
    }

    private static String copyAndHash(Path source, Path destination) throws IOException {
        List<Path> files = new ArrayList<>();
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            int visited;
            @Override public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) throws IOException {
                if (++visited > 100000) throw new IOException("预览快照目录数量超过限制");
                if (!directory.equals(source) && EXCLUDED.contains(directory.getFileName().toString())) return FileVisitResult.SKIP_SUBTREE;
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (EXCLUDED.contains(file.getFileName().toString())) return FileVisitResult.CONTINUE;
                if (++visited > 100000) throw new IOException("预览快照文件数量超过限制");
                if (!attributes.isRegularFile()) throw new IOException("预览源码快照仅支持普通文件，检测到链接或特殊文件：" + source.relativize(file));
                files.add(file);
                return FileVisitResult.CONTINUE;
            }
        });
        files.sort(Comparator.comparing(path -> source.relativize(path).toString()));
        MessageDigest digest = digest();
        long total = 0;
        for (Path file : files) {
            long size = Files.size(file);
            total += size;
            if (size > 32L * 1024 * 1024 || total > 512L * 1024 * 1024) throw new IOException("预览源码快照超过大小限制（单文件32MB，总计512MB）");
            byte[] bytes;
            try (var input = Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                bytes = input.readNBytes(32 * 1024 * 1024 + 1);
            }
            if (bytes.length != size) throw new IOException("捕获预览快照时源码文件大小发生变化");
            String relative = source.relativize(file).toString().replace('\\', '/');
            digest.update(relative.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(hash(bytes).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if (destination != null) {
                Path target = destination.resolve(source.relativize(file));
                Files.createDirectories(target.getParent());
                Files.write(target, bytes);
                if (Files.isExecutable(file)) target.toFile().setExecutable(true, true);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    static String hash(String value) { return hash(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    private static String hash(byte[] value) { return HexFormat.of().formatHex(digest().digest(value)); }
    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }
    @Override public void close() { PreviewDependencyInstaller.deleteQuietly(snapshot); }

    record Lease(Path repository, FileChannel channel, FileLock lock) implements AutoCloseable {
        @Override public void close() throws IOException {
            try { lock.close(); } finally { channel.close(); }
        }
    }
}
