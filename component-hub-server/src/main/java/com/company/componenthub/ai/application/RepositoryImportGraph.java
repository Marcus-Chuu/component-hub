package com.company.componenthub.ai.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * description : 按 import 图从组件入口递归收集依赖文件，组装模型上下文与预览源码包。
 * 组件引用父目录、兄弟目录或深层工具函数的文件都会按真实依赖关系被带上，
 * 不再依赖“入口所在目录向下若干层”的盲扫；超出上限的部分会记录在 skipped 中。
 */
public final class RepositoryImportGraph {
    /**
     * 预览源码包与上下文最多包含的文件数
     */
    private static final int MAX_FILES = 30;

    /**
     * 单个文件最大字节数
     */
    private static final long MAX_FILE_BYTES = 256 * 1024;

    /**
     * 解析相对路径时可补全的扩展名，顺序即优先级
     */
    private static final List<String> RESOLVE_EXTENSIONS = List.of(
            ".vue", ".ts", ".tsx", ".js", ".jsx", ".mjs", ".cjs", ".json", ".css", ".scss", ".less", ".sass");

    /**
     * 静态资源扩展名：运行时按空模块处理，不进入源码包也不报缺失
     */
    private static final Set<String> ASSET_EXTENSIONS = Set.of(
            ".svg", ".png", ".jpg", ".jpeg", ".gif", ".webp", ".ico", ".bmp", ".avif",
            ".woff", ".woff2", ".ttf", ".eot", ".otf", ".mp4", ".webm", ".mp3", ".wav", ".pdf", ".zip");

    /**
     * 源码中的依赖声明匹配：from 'x' / import 'x' / import('x') / require('x') / @import 'x'
     */
    private static final Pattern SPECIFIER = Pattern.compile(
            "(?:from|import|require|@import|@use|@forward)\\s*\\(?\\s*['\"]([^'\"]+)['\"]");

    /**
     * 仅类型导入语句匹配：import type ... from 'x'
     */
    private static final Pattern TYPE_IMPORT = Pattern.compile(
            "import\\s+type\\s+[^;]*?from\\s*['\"][^'\"]+['\"]\\s*;?");

    /**
     * 别名配置匹配：resolve(__dirname, 'src') 或 path.join(__dirname, './src')
     */
    private static final Pattern ALIAS_RESOLVE = Pattern.compile(
            "['\"]([^'\"]+)['\"]\\s*:\\s*(?:path\\.)?(?:resolve|join)\\s*\\([^)]*?['\"]([^'\"]+)['\"]\\s*\\)");

    /**
     * 别名配置匹配：'@': 'src' 这类简单写法
     */
    private static final Pattern ALIAS_PLAIN = Pattern.compile("['\"]([@~][^'\"]*)['\"]\\s*:\\s*['\"]([^'\"]+)['\"]");

    /**
     * tsconfig / jsconfig 名称
     */
    private static final List<String> TSCONFIG_NAMES = List.of("tsconfig.json", "jsconfig.json");

    /**
     * 打包工具配置名称
     */
    private static final List<String> BUNDLER_CONFIG_NAMES = List.of(
            "vite.config.ts", "vite.config.js", "vite.config.mts", "vite.config.mjs", "vite.config.cts", "vite.config.cjs",
            "vue.config.js", "webpack.config.js");

    /**
     * JSON 解析器
     */
    // 使用 JSONC 语法解析，不用正则删除注释，以免损坏 "@/*"、"src/**/*.ts" 等字符串。
    private static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS, JsonReadFeature.ALLOW_TRAILING_COMMA)
            .build();

    private RepositoryImportGraph() {
    }

    /**
     * description : 依赖解析结果
     *
     * @param context 模型上下文，文件之间用 --- 路径 --- 标记分隔
     * @param packagedFiles 已进入上下文的仓库相对路径，入口文件永远在第一位
     * @param skipped 因大小或数量上限被跳过的文件说明
     * @param aliases 本次解析使用的别名前缀到仓库相对目录映射
     */
    public record Result(String context, List<String> packagedFiles, List<String> skipped,
                         Map<String, String> aliases) {
    }

    /**
     * description : 从入口文件出发按 import 图收集依赖
     *
     * @param workTree 仓库工作目录
     * @param entry 组件入口文件
     * @param maxContextBytes 上下文最大字节数
     * @return 解析结果
     */
    public static Result resolve(Path workTree, Path entry, int maxContextBytes) {
        return resolve(workTree, entry, maxContextBytes, "");
    }

    /**
     * description : 从入口文件出发按 import 图收集依赖，并叠加仓库配置里手填的路径别名
     *
     * @param workTree 仓库工作目录
     * @param entry 组件入口文件
     * @param maxContextBytes 上下文最大字节数
     * @param configuredAliases 仓库配置的路径别名，形如 @=src, ~=src/components
     * @return 解析结果
     */
    public static Result resolve(Path workTree, Path entry, int maxContextBytes, String configuredAliases) {
        Path root = workTree.toAbsolutePath().normalize();
        return resolveWithAliases(root, entry, maxContextBytes, aliases(root, configuredAliases));
    }

    static Result resolveWithAliases(Path root, Path entry, int maxContextBytes, Map<String, String> aliases) {
        root = root.toAbsolutePath().normalize();
        Path start = entry.toAbsolutePath().normalize();
        List<String> packaged = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        StringBuilder builder = new StringBuilder();
        Deque<Path> queue = new ArrayDeque<>();
        Set<Path> visited = new HashSet<>();
        if (start.startsWith(root) && Files.isRegularFile(start)) queue.add(start);
        long bytes = 0;
        while (!queue.isEmpty()) {
            Path file = queue.poll();
            if (!visited.add(file)) continue;
            String relative = relative(root, file);
            if (packaged.size() >= MAX_FILES) {
                skipped.add(relative + "（超过 " + MAX_FILES + " 个文件上限）");
                continue;
            }
            String content;
            try {
                if (!file.toRealPath().startsWith(root.toRealPath())) {
                    skipped.add(relative + "（实际路径超出仓库）");
                    continue;
                }
                if (Files.size(file) > MAX_FILE_BYTES) {
                    skipped.add(relative + "（超过 256KB 上限）");
                    continue;
                }
                content = Files.readString(file, StandardCharsets.UTF_8).replace("\u0000", "");
            } catch (IOException exception) {
                skipped.add(relative + "（读取失败：" + exception.getMessage() + "）");
                continue;
            }
            long size = content.getBytes(StandardCharsets.UTF_8).length;
            if (bytes + size > maxContextBytes) {
                skipped.add(relative + "（超过上下文大小上限）");
                continue;
            }
            builder.append("\n--- ").append(relative).append(" ---\n").append(content).append('\n');
            packaged.add(relative);
            bytes += size;
            for (String specifier : specifiers(content)) {
                Path dependency = resolveSpecifier(root, file, specifier, aliases);
                if (dependency != null && !visited.contains(dependency)) queue.add(dependency);
            }
        }
        return new Result(builder.toString(), List.copyOf(packaged), List.copyOf(skipped), Map.copyOf(aliases));
    }

    /**
     * description : 解析单个依赖声明对应的仓库文件
     *
     * @param workTree 仓库工作目录
     * @param from 引用方文件
     * @param specifier 依赖声明原文
     * @param aliases 别名前缀到仓库相对目录的映射
     * @return 命中的文件，外部包或资源类返回 null
     */
    static Path resolveSpecifier(Path workTree, Path from, String specifier, Map<String, String> aliases) {
        String raw = cleanSpecifier(specifier);
        if (raw.isEmpty()) return null;
        if (isAssetSpecifier(raw)) return null;
        String relative = null;
        if (raw.startsWith(".")) {
            Path parent = from.getParent();
            if (parent == null) return null;
            relative = relative(workTree, parent.resolve(raw).normalize());
            if (relative.startsWith("..")) return null;
        } else {
            for (Map.Entry<String, String> alias : aliases.entrySet()) {
                if (!raw.startsWith(alias.getKey())) continue;
                relative = alias.getValue() + raw.substring(alias.getKey().length());
                break;
            }
        }
        if (relative == null) return null;
        Path candidate = workTree.resolve(relative).normalize();
        if (!candidate.startsWith(workTree)) return null;
        return complete(candidate);
    }

    /**
     * description : 去掉依赖声明里的查询串、哈希、导入后缀与协议
     *
     * @param specifier 依赖声明原文
     * @return 清理后的路径
     */
    static String cleanSpecifier(String specifier) {
        String raw = specifier == null ? "" : specifier.trim().replace('\\', '/');
        if (raw.startsWith("data:") || raw.startsWith("http:") || raw.startsWith("https:") || raw.startsWith("//")) return "";
        int query = raw.indexOf('?');
        if (query >= 0) raw = raw.substring(0, query);
        int hash = raw.indexOf('#');
        if (hash >= 0) raw = raw.substring(0, hash);
        return raw.trim();
    }

    /**
     * description : 判断依赖声明是否指向静态资源
     *
     * @param specifier 依赖声明
     * @return 判断结果
     */
    static boolean isAssetSpecifier(String specifier) {
        String lower = specifier.toLowerCase(Locale.ROOT);
        return ASSET_EXTENSIONS.stream().anyMatch(lower::endsWith);
    }

    /**
     * description : 判断依赖声明是否为企业外部包
     *
     * @param specifier 依赖声明原文
     * @return 判断结果
     */
    static boolean isExternalSpecifier(String specifier) {
        String raw = cleanSpecifier(specifier);
        return !raw.isEmpty() && !raw.startsWith(".") && !raw.startsWith("@/") && !raw.startsWith("~/");
    }

    /**
     * description : 提取外部包名（去掉子路径）
     *
     * @param specifier 依赖声明原文
     * @return 包名
     */
    static String packageName(String specifier) {
        String raw = cleanSpecifier(specifier);
        String[] parts = raw.split("/", 3);
        if (raw.startsWith("@") && parts.length > 1) return parts[0] + "/" + parts[1];
        return parts[0];
    }

    /**
     * description : 读取源码中出现的依赖声明
     *
     * @param content 文件内容
     * @return 依赖声明列表
     */
    static List<String> specifiers(String content) {
        List<String> found = new ArrayList<>();
        Matcher matcher = SPECIFIER.matcher(content);
        while (matcher.find()) {
            String value = matcher.group(1);
            if (value != null && !value.isBlank()) found.add(value);
        }
        return found;
    }

    /**
     * description : 判断依赖声明是否命中仓库内别名
     *
     * @param aliases 别名映射
     * @param specifier 依赖声明
     * @return 判断结果
     */
    static boolean isAliasSpecifier(Map<String, String> aliases, String specifier) {
        if (aliases == null || aliases.isEmpty()) return false;
        String clean = cleanSpecifier(specifier);
        return aliases.keySet().stream().anyMatch(clean::startsWith);
    }

    /**
     * description : 读取运行期真正会加载的依赖声明，去掉只是标注类型的 import type
     *
     * @param content 文件内容
     * @return 依赖声明列表
     */
    static List<String> runtimeSpecifiers(String content) {
        if (content == null || content.isBlank()) return List.of();
        return specifiers(TYPE_IMPORT.matcher(content).replaceAll(""));
    }

    /**
     * description : 按扩展名与 index 文件补全候选路径
     *
     * @param candidate 候选路径
     * @return 命中的文件，未命中返回 null
     */
    private static Path complete(Path candidate) {
        if (Files.isRegularFile(candidate)) return candidate;
        for (String extension : RESOLVE_EXTENSIONS) {
            Path withExtension = Path.of(candidate + extension);
            if (Files.isRegularFile(withExtension)) return withExtension;
        }
        for (String extension : RESOLVE_EXTENSIONS) {
            Path index = candidate.resolve("index" + extension);
            if (Files.isRegularFile(index)) return index;
        }
        return null;
    }

    /**
     * description : 读取仓库中的路径别名配置
     *
     * @param workTree 仓库工作目录
     * @return 别名前缀到仓库相对目录的映射，前缀与目录均以 / 结尾
     */
    static Map<String, String> aliases(Path workTree) {
        return aliases(workTree, "");
    }

    /**
     * description : 读取仓库中的路径别名配置，仓库配置里手填的别名优先级最高
     *
     * @param workTree 仓库工作目录
     * @param configuredAliases 仓库配置的路径别名，形如 @=src, ~=src/components
     * @return 别名前缀到仓库相对目录的映射，前缀与目录均以 / 结尾
     */
    static Map<String, String> aliases(Path workTree, String configuredAliases) {
        LinkedHashMap<String, String> aliases = new LinkedHashMap<>(configuredAliasPairs(configuredAliases));
        for (String name : TSCONFIG_NAMES) {
            tsconfigAliases(workTree.resolve(name)).forEach(aliases::putIfAbsent);
        }
        for (String name : BUNDLER_CONFIG_NAMES) {
            bundlerAliases(workTree.resolve(name)).forEach(aliases::putIfAbsent);
        }
        // 兜底：Vue 项目最常见的 @ / ~ 指向 src
        aliases.putIfAbsent("@/", "src/");
        aliases.putIfAbsent("~/", "src/");
        return aliases;
    }

    /**
     * description : 解析仓库配置里手填的路径别名，支持 @=src、@/*=src/*、多个用逗号或分号分隔
     *
     * @param configuredAliases 配置原文
     * @return 别名映射
     */
    static Map<String, String> configuredAliasPairs(String configuredAliases) {
        LinkedHashMap<String, String> pairs = new LinkedHashMap<>();
        if (configuredAliases == null || configuredAliases.isBlank()) return pairs;
        for (String pair : configuredAliases.split("[,;\\n]")) {
            int separator = pair.indexOf('=');
            if (separator <= 0) continue;
            putAlias(pairs, pair.substring(0, separator), pair.substring(separator + 1), false);
        }
        return pairs;
    }

    /**
     * description : 读取 tsconfig / jsconfig 的 paths 配置
     *
     * @param config 配置文件
     * @return 别名映射
     */
    private static Map<String, String> tsconfigAliases(Path config) {
        LinkedHashMap<String, String> aliases = new LinkedHashMap<>();
        JsonNode paths = readJson(config).path("compilerOptions").path("paths");
        if (!paths.isObject()) return aliases;
        paths.fields().forEachRemaining(entry -> {
            JsonNode values = entry.getValue();
            if (!values.isArray() || values.isEmpty()) return;
            String target = values.get(0).asText("");
            if (target.isBlank()) return;
            putAlias(aliases, entry.getKey(), target);
        });
        return aliases;
    }

    /**
     * description : 简易扫描打包工具配置中的 alias 配置
     *
     * @param config 配置文件
     * @return 别名映射
     */
    private static Map<String, String> bundlerAliases(Path config) {
        LinkedHashMap<String, String> aliases = new LinkedHashMap<>();
        if (!Files.isRegularFile(config, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return aliases;
        String content;
        try {
            content = Files.readString(config, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            return aliases;
        }
        Matcher resolved = ALIAS_RESOLVE.matcher(content);
        while (resolved.find()) putAlias(aliases, resolved.group(1), resolved.group(2));
        Matcher plain = ALIAS_PLAIN.matcher(content);
        while (plain.find()) putAlias(aliases, plain.group(1), plain.group(2));
        return aliases;
    }

    /**
     * description : 规整别名前缀与目标目录
     *
     * @param aliases 别名映射
     * @param rawKey 原始前缀
     * @param rawTarget 原始目标
     */
    private static void putAlias(Map<String, String> aliases, String rawKey, String rawTarget) {
        putAlias(aliases, rawKey, rawTarget, true);
    }

    /**
     * description : 规整别名前缀与目标目录
     *
     * @param aliases 别名映射
     * @param rawKey 原始前缀
     * @param rawTarget 原始目标
     * @param requireSigil 是否只接受 @ / ~ 开头的前缀
     */
    private static void putAlias(Map<String, String> aliases, String rawKey, String rawTarget, boolean requireSigil) {
        String key = rawKey == null ? "" : rawKey.trim().replace("*", "");
        String target = rawTarget == null ? "" : rawTarget.trim().replace("*", "").replace('\\', '/');
        if (key.isEmpty() || target.isEmpty()) return;
        if (requireSigil && !key.startsWith("@") && !key.startsWith("~")) return;
        target = target.replaceFirst("^\\./", "").replaceFirst("^/", "");
        if (!target.endsWith("/")) target = target + "/";
        if (!key.endsWith("/")) key = key + "/";
        aliases.putIfAbsent(key, target);
    }

    /**
     * description : 宽松解析带注释的 JSON 配置
     *
     * @param config 配置文件
     * @return 根节点，解析失败返回空对象
     */
    private static JsonNode readJson(Path config) {
        if (!Files.isRegularFile(config, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return MAPPER.createObjectNode();
        try {
            String text = Files.readString(config, StandardCharsets.UTF_8);
            return MAPPER.readTree(text);
        } catch (IOException exception) {
            return MAPPER.createObjectNode();
        }
    }

    /**
     * description : 转换为仓库相对路径
     *
     * @param root 仓库根目录
     * @param path 文件路径
     * @return 相对路径，正斜杠分隔
     */
    private static String relative(Path root, Path path) {
        return root.relativize(path).toString().replace('\\', '/');
    }
}
