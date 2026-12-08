package com.company.componenthub.ai.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 供模型 Agent 按需读取当前组件仓库文件的工具
 * 仓库任务执行前由 AiTaskService 通过 {@link #bind(Path)} 绑定仓库根目录，
 * 单文件解析模式不绑定，工具会提示模型没有可读取的仓库
 */
@Component
public class RepoFileReader {
    /**
     * 当前任务仓库根目录（线程上下文）
     */
    private static final ThreadLocal<Path> WORKTREE = new ThreadLocal<>();

    /**
     * 单文件最大字节数
     */
    private static final long MAX_FILE_BYTES = 256 * 1024;

    /**
     * 目录列表最大条目数
     */
    private static final int MAX_LIST_ENTRIES = 100;

    /**
     * 单文件内容最大字符数
     */
    private static final int MAX_CONTENT_CHARS = 64 * 1024;

    /**
     * 允许模型读取的文件扩展名
     */
    private static final Set<String> READABLE_EXTENSIONS = Set.of(
            ".vue", ".ts", ".tsx", ".js", ".jsx", ".json", ".md", ".txt", ".css", ".scss", ".less", ".html");

    /**
     * 参与组件扫描的文件扩展名
     */
    private static final Set<String> SCAN_EXTENSIONS = Set.of(
            ".vue", ".ts", ".tsx", ".js", ".jsx", ".css", ".scss", ".less", ".html", ".md", ".txt");

    /**
     * 扫描时忽略的文件名
     */
    private static final Set<String> SCAN_IGNORED_NAMES = Set.of(
            ".gitignore", ".npmignore", ".eslintignore", ".prettierignore", ".dockerignore", ".DS_Store",
            "package-lock.json", "pnpm-lock.yaml", "yarn.lock", "npm-shrinkwrap.json");

    /**
     * 扫描时排除的目录段
     */
    private static final Set<String> BLOCKED_SEGMENTS = Set.of("node_modules", ".git", ".svn", ".hg", ".component-hub-preview", "dist", "target");

    /**
     * description : 将当前任务仓库绑定到虚拟线程上下文
     *
     * @param workTree 仓库目录
     */
    public static void bind(Path workTree) {
        WORKTREE.set(workTree.toAbsolutePath().normalize());
    }

    /**
     * description : 清除当前任务仓库绑定
     */
    public static void unbind() {
        WORKTREE.remove();
    }

    public static Path boundRepository() { return WORKTREE.get(); }

    /**
     * description : 供模型列出仓库相对目录
     *
     * @param relativePath 相对目录
     * @return 文件列表
     */
    @Tool(name = "list_repo_directory", description = "列出当前组件仓库中指定相对目录下的文件和子目录名称（仅一层），用于定位组件及其 import 关联文件。")
    public String listDirectory(@ToolParam(description = "仓库内的相对目录路径，例如 src/components/Button；传空字符串表示仓库根目录") String relativePath) {
        Path root = WORKTREE.get();
        if (root == null) return "当前任务没有可读取的仓库（单文件解析模式），请直接基于已有上下文完成解析。";
        Path dir = resolve(root, relativePath == null ? "" : relativePath);
        if (dir == null) return "非法路径：不允许越出仓库目录。";
        if (!Files.isDirectory(dir)) return "目录不存在: " + rel(root, dir);
        List<String> entries = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            stream.sorted(Comparator.comparing(item -> item.getFileName().toString()))
                    .limit(MAX_LIST_ENTRIES)
                    .forEach(item -> {
                        String name = item.getFileName().toString();
                        if (Files.isDirectory(item)) entries.add(name + "/");
                        else if (isReadable(item)) entries.add(name);
                    });
        } catch (IOException e) {
            return "读取目录失败: " + e.getMessage();
        }
        if (entries.isEmpty()) return "目录为空或没有可读文件。";
        return "目录 " + rel(root, dir) + " 下的条目（共 " + entries.size() + " 个）：\n" + String.join("\n", entries);
    }

    /**
     * description : 供模型读取仓库内受限文本文件
     *
     * @param relativePath 相对路径
     * @return 文件内容
     */
    @Tool(name = "read_repo_file", description = "读取当前组件仓库中指定相对路径的文件内容（UTF-8 文本，最大 256KB），用于查看 import 引用的关联文件。")
    public String readFile(@ToolParam(description = "仓库内的相对文件路径，例如 src/components/Button/types.ts") String relativePath) {
        Path root = WORKTREE.get();
        if (root == null) return "当前任务没有可读取的仓库（单文件解析模式），请直接基于已有上下文完成解析。";
        if (relativePath == null || relativePath.isBlank()) return "请提供相对文件路径。";
        Path file = resolve(root, relativePath);
        if (file == null) return "非法路径：不允许越出仓库目录。";
        if (!Files.isRegularFile(file)) return "文件不存在: " + rel(root, file);
        if (!isReadable(file)) return "该文件不是可读取的文本类型或位于忽略目录。";
        try {
            long size = Files.size(file);
            if (size > MAX_FILE_BYTES) return "文件过大（" + size + " 字节），超过 256KB 上限，已跳过: " + rel(root, file);
            String content = Files.readString(file, StandardCharsets.UTF_8);
            if (content.length() > MAX_CONTENT_CHARS) {
                content = content.substring(0, MAX_CONTENT_CHARS) + "\n...(内容过长已截断)";
            }
            return "--- " + rel(root, file) + " ---\n" + content;
        } catch (IOException e) {
            return "读取文件失败: " + e.getMessage();
        }
    }

    @Tool(name = "scan_repo_files", description = "递归遍历当前组件仓库的源码文件，自动过滤无需识别的文件（node_modules/.git/dist/target 目录、json、图片字体、锁文件、ignore 文件、min.js/map 等），返回可识别文件的相对路径列表，用于定位组件入口。")
    public String scanRepoFiles(@ToolParam(description = "起始目录，传空字符串从仓库根目录开始") String relativePath,
                                @ToolParam(description = "单次最多返回的文件数，默认 200，最大 500") Integer maxResults) {
        Path root = WORKTREE.get();
        if (root == null) return "当前任务没有可读取的仓库（单文件解析模式）。";
        Path dir = resolve(root, relativePath == null ? "" : relativePath);
        if (dir == null) return "非法路径：不允许越出仓库目录。";
        if (!Files.isDirectory(dir)) return "目录不存在: " + rel(root, dir);
        int limit = maxResults == null ? 200 : Math.min(Math.max(maxResults, 1), 500);
        List<String> files = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(dir)) {
            stream.filter(Files::isRegularFile)
                    .filter(RepoFileReader::isScannable)
                    .sorted(Comparator.comparing(item -> rel(root, item)))
                    .limit(limit)
                    .forEach(item -> files.add(rel(root, item)));
        } catch (IOException e) {
            return "遍历目录失败: " + e.getMessage();
        }
        if (files.isEmpty()) return "没有发现可识别的源码文件。";
        String joined = String.join("\n", files);
        if (files.size() >= limit) joined += "\n...(结果超过 " + limit + " 条已截断，可指定子目录继续扫描)";
        return "可识别文件（共 " + files.size() + " 个）：\n" + joined;
    }

    /**
     * description : 在仓库根目录内解析安全路径
     *
     * @param root 仓库根目录
     * @param raw 原始路径
     * @return 安全路径
     */
    private static Path resolve(Path root, String raw) {
        String path = raw.trim().replace('\\', '/').replaceFirst("^/+", "");
        if (path.isEmpty()) return root;
        for (String segment : path.split("/")) {
            if (segment.equals("..")) return null;
        }
        Path resolved = root.resolve(path).normalize();
        return resolved.startsWith(root) ? resolved : null;
    }

    /**
     * description : 判断文件是否属于模型允许读取的类型和大小
     *
     * @param path 文件路径
     * @return 判断结果
     */
    private static boolean isReadable(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.startsWith(".env")) return false;
        if (name.endsWith(".pem") || name.endsWith(".key") || name.endsWith(".p12") || name.endsWith(".jks")) return false;
        for (Path part : path) {
            if (BLOCKED_SEGMENTS.contains(part.toString())) return false;
        }
        return READABLE_EXTENSIONS.stream().anyMatch(name::endsWith);
    }

    /**
     * description : 判断目录是否允许模型扫描
     *
     * @param path 文件路径
     * @return 判断结果
     */
    private static boolean isScannable(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (SCAN_IGNORED_NAMES.contains(name)) return false;
        if (name.endsWith(".min.js") || name.endsWith(".min.css") || name.endsWith(".map")) return false;
        for (Path part : path) {
            if (BLOCKED_SEGMENTS.contains(part.toString())) return false;
        }
        return SCAN_EXTENSIONS.stream().anyMatch(name::endsWith);
    }

    /**
     * description : 转换为标准仓库相对路径
     *
     * @param root 仓库根目录
     * @param path 路径
     * @return 相对路径
     */
    private static String rel(Path root, Path path) {
        return root.relativize(path).toString().replace('\\', '/');
    }
}
