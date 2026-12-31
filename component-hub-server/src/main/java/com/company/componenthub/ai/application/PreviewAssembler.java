package com.company.componenthub.ai.application;

import com.company.componenthub.ai.dto.AiDtos;
import com.company.componenthub.component.dto.CatalogDtos;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * description : 从 AI 已读取的源码上下文组装受限动态预览源码包
 */
@Component
public class PreviewAssembler {
    /**
     * 预览包最大文件数
     */
    private static final int MAX_FILES = 30;

    /**
     * 预览包最大总字节数
     */
    private static final int MAX_TOTAL_BYTES = 1024 * 1024;

    /**
     * 文件分隔标记匹配
     */
    private static final Pattern FILE_MARKER = Pattern.compile("(?m)^---\\s+(.+?)\\s+---\\s*$");

    /**
     * 允许引用的外部模块
     */
    private static final Set<String> ALLOWED_EXTERNAL_MODULES = Set.of("vue", "element-plus", "element-ui");

    /**
     * 沙箱未预置依赖的提示前缀，服务端打包成功后会由打包器重写
     */
    static final String SANDBOX_WARNING_PREFIX = "以下依赖未在预览沙箱中预置，运行前需要接入企业依赖：";

    /**
     * 允许打包进预览的扩展名
     */
    private static final Set<String> PREVIEW_EXTENSIONS = Set.of(
            ".vue", ".js", ".mjs", ".cjs", ".ts", ".tsx", ".jsx", ".json", ".css", ".scss", ".less", ".sass");

    /**
     * 解析仓库内相对依赖时可补全的扩展名，与运行时查找顺序保持一致
     */
    private static final List<String> RESOLVE_VARIANTS = List.of(
            ".vue", ".ts", ".tsx", ".js", ".jsx", ".mjs", ".cjs", ".json", ".css", ".scss", ".less", ".sass");

    /**
     * description : 组装预览配置
     *
     * @param sourceName 来源名称
     * @param context 源码上下文
     * @param draft 草稿
     * @param fileMode 是否单文件
     * @return 预览配置
     */
    public CatalogDtos.ComponentPreview assemble(String sourceName, String context,
                                                  AiDtos.ComponentDraft draft, boolean fileMode) {
        return assemble(sourceName, context, draft, fileMode, Map.of());
    }

    /**
     * description : 组装预览配置
     *
     * @param sourceName 来源名称
     * @param context 源码上下文
     * @param draft 草稿
     * @param fileMode 是否单文件
     * @param aliases 仓库路径别名，用于判断别名导入的关联文件是否齐全
     * @return 预览配置
     */
    public CatalogDtos.ComponentPreview assemble(String sourceName, String context, AiDtos.ComponentDraft draft,
                                                  boolean fileMode, Map<String, String> aliases) {
        if (context == null || context.isBlank()) return null;
        List<String> warnings = new ArrayList<>();
        LinkedHashMap<String, String> files = fileMode
                ? singleFile(sourceName, context)
                : markedFiles(context, warnings);
        if (files.isEmpty()) return null;

        String entryFile = locateEntry(sourceName, files);
        if (entryFile == null || !ComponentFileDetector.hasComponentExtension(entryFile)) {
            return null;
        }
        Set<String> unsupported = unsupportedModules(files, aliases);
        if (!unsupported.isEmpty()) {
            warnings.add(SANDBOX_WARNING_PREFIX + String.join("、", unsupported));
        }
        Set<String> missing = missingDependencies(files, aliases);
        if (!missing.isEmpty()) {
            warnings.add("以下关联文件没有进入预览包，预览可能不完整：" + String.join("、", missing)
                    + "；请重新解析组件以按依赖关系补齐文件。");
        }
        if (fileMode) warnings.add("单文件预览不包含仓库内的局部运行依赖。");
        String defaultSlot = defaultSlot(draft);
        return new CatalogDtos.ComponentPreview(entryFile, files, defaultSlot, warnings);
    }

    /**
     * description : 构造单文件源码包
     *
     * @param sourceName 来源名称
     * @param context 源码上下文
     * @return 源码文件映射
     */
    private LinkedHashMap<String, String> singleFile(String sourceName, String context) {
        LinkedHashMap<String, String> files = new LinkedHashMap<>();
        String path = normalizePath(sourceName);
        if (path == null || !hasPreviewExtension(path)) return files;
        files.put(path, context.replace("\u0000", ""));
        return files;
    }

    /**
     * description : 按文件标记拆分仓库上下文
     *
     * @param context 源码上下文
     * @param warnings 警告列表
     * @return 源码文件映射
     */
    private LinkedHashMap<String, String> markedFiles(String context, List<String> warnings) {
        LinkedHashMap<String, String> files = new LinkedHashMap<>();
        Matcher matcher = FILE_MARKER.matcher(context);
        List<Marker> markers = new ArrayList<>();
        while (matcher.find()) markers.add(new Marker(matcher.group(1), matcher.end(), matcher.start()));
        int totalBytes = 0;
        for (int index = 0; index < markers.size() && files.size() < MAX_FILES; index++) {
            Marker marker = markers.get(index);
            String path = normalizePath(marker.path());
            if (path == null || !hasPreviewExtension(path)) continue;
            int end = index + 1 < markers.size() ? markers.get(index + 1).markerStart() : context.length();
            String content = context.substring(marker.contentStart(), end).replaceFirst("^[\\r\\n]+", "")
                    .replace("\u0000", "");
            int bytes = content.getBytes(StandardCharsets.UTF_8).length;
            if (totalBytes + bytes > MAX_TOTAL_BYTES) {
                warnings.add("预览源码包超过 1 MB，已忽略部分非入口依赖文件。");
                break;
            }
            files.put(path, content);
            totalBytes += bytes;
        }
        if (markers.size() > MAX_FILES) warnings.add("预览最多载入 30 个关联文件，其余文件已忽略。");
        return files;
    }

    /**
     * description : 定位 Vue 或 React 预览入口
     *
     * @param sourceName 来源名称
     * @param files 源码文件映射
     * @return 入口路径
     */
    private String locateEntry(String sourceName, Map<String, String> files) {
        String requested = normalizePath(sourceName);
        if (requested != null && files.containsKey(requested)) return requested;
        if (requested != null) {
            String fileName = requested.substring(requested.lastIndexOf('/') + 1);
            String match = files.keySet().stream()
                    .filter(path -> path.equalsIgnoreCase(requested) || path.endsWith("/" + fileName))
                    .findFirst().orElse(null);
            if (match != null) return match;
        }
        return files.keySet().stream().filter(ComponentFileDetector::hasComponentExtension)
                .findFirst().orElse(null);
    }

    /**
     * description : 找出预览沙箱未预置的外部模块
     *
     * @param files 源码文件映射
     * @return 模块名
     */
    /**
     * description : 找出预览沙箱未预置的外部依赖
     *
     * @param files 预览源码包
     * @param aliases 仓库路径别名，命中别名的声明属于仓库内部依赖
     * @return 依赖包名
     */
    private Set<String> unsupportedModules(Map<String, String> files, Map<String, String> aliases) {
        Set<String> modules = new LinkedHashSet<>();
        for (String content : files.values()) {
            for (String specifier : RepositoryImportGraph.runtimeSpecifiers(content)) {
                if (!RepositoryImportGraph.isExternalSpecifier(specifier)) continue;
                if (RepositoryImportGraph.isAssetSpecifier(specifier)) continue;
                if (RepositoryImportGraph.isAliasSpecifier(aliases, specifier)) continue;
                String packageName = RepositoryImportGraph.packageName(specifier);
                if (!ALLOWED_EXTERNAL_MODULES.contains(packageName)) modules.add(packageName);
            }
        }
        return modules;
    }

    /**
     * description : 找出源码引用了但没有进入预览包的仓库内关联文件
     *
     * @param files 预览源码包
     * @param aliases 仓库路径别名
     * @return 缺失说明列表
     */
    private Set<String> missingDependencies(Map<String, String> files, Map<String, String> aliases) {
        LinkedHashMap<String, String> effective = new LinkedHashMap<>();
        if (aliases != null) effective.putAll(aliases);
        effective.putIfAbsent("@/", "src/");
        effective.putIfAbsent("~/", "src/");
        Set<String> missing = new LinkedHashSet<>();
        for (Map.Entry<String, String> file : files.entrySet()) {
            for (String specifier : RepositoryImportGraph.specifiers(file.getValue())) {
                String clean = RepositoryImportGraph.cleanSpecifier(specifier);
                if (clean.isEmpty() || RepositoryImportGraph.isAssetSpecifier(clean)) continue;
                String base = clean.startsWith(".")
                        ? resolveRelative(file.getKey(), clean)
                        : aliasTarget(effective, clean);
                // 未识别的别名与外部包交给“未预置依赖”提示处理，这里不误报缺失
                if (base == null) continue;
                if (findInPackage(files, base) != null) continue;
                missing.add(file.getKey() + " 引用的 " + clean);
            }
        }
        return missing;
    }

    /**
     * description : 按别名配置解析依赖声明的候选路径
     *
     * @param aliases 别名映射
     * @param specifier 依赖声明
     * @return 候选路径，不是仓库内别名时返回 null
     */
    private static String aliasTarget(Map<String, String> aliases, String specifier) {
        String matchedPrefix = null;
        for (String prefix : aliases.keySet()) {
            if (!specifier.startsWith(prefix)) continue;
            if (matchedPrefix == null || prefix.length() > matchedPrefix.length()) matchedPrefix = prefix;
        }
        return matchedPrefix == null ? null : aliases.get(matchedPrefix) + specifier.substring(matchedPrefix.length());
    }

    /**
     * description : 按引用方路径计算相对依赖的候选路径
     *
     * @param from 引用方文件路径
     * @param specifier 相对依赖声明
     * @return 候选路径，越出仓库时返回 null
     */
    private static String resolveRelative(String from, String specifier) {
        List<String> parts = new ArrayList<>();
        String[] segments = from.split("/");
        for (int index = 0; index < segments.length - 1; index++) parts.add(segments[index]);
        for (String part : specifier.split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..")) {
                if (parts.isEmpty()) return null;
                parts.remove(parts.size() - 1);
                continue;
            }
            parts.add(part);
        }
        return String.join("/", parts);
    }

    /**
     * description : 在预览包内按扩展名与 index 文件补全查找
     *
     * @param files 预览源码包
     * @param base 候选路径
     * @return 命中的路径，未命中返回 null
     */
    private static String findInPackage(Map<String, String> files, String base) {
        if (base == null || base.isEmpty()) return null;
        if (files.containsKey(base)) return base;
        for (String extension : RESOLVE_VARIANTS) {
            if (files.containsKey(base + extension)) return base + extension;
        }
        for (String extension : RESOLVE_VARIANTS) {
            String index = base + "/index" + extension;
            if (files.containsKey(index)) return index;
        }
        return null;
    }

    /**
     * description : 根据属性生成默认插槽文本
     *
     * @param draft 草稿
     * @return 默认插槽
     */
    private String defaultSlot(AiDtos.ComponentDraft draft) {
        if (draft != null && draft.slots() != null) {
            return draft.slots().stream().filter(slot -> "default".equals(slot.name()))
                    .map(AiDtos.SlotDraft::fallbackContent).filter(value -> value != null && !value.isBlank())
                    .findFirst().orElse("预览内容");
        }
        return "预览内容";
    }

    /**
     * description : 判断扩展名是否可进入预览包
     *
     * @param path 文件路径
     * @return 判断结果
     */
    private boolean hasPreviewExtension(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        return PREVIEW_EXTENSIONS.stream().anyMatch(lower::endsWith);
    }

    /**
     * description : 规范化并限制源码相对路径
     *
     * @param raw 原始路径
     * @return 安全路径
     */
    private String normalizePath(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String path = raw.trim().replace('\\', '/').replaceFirst("^\\./", "").replaceFirst("^/+", "");
        if (path.contains("../") || path.equals("..") || path.length() > 512) return null;
        return path;
    }

    /**
     * description : 源码文件标记位置
     */
    private record Marker(String path, int contentStart, int markerStart) {
    }
}
