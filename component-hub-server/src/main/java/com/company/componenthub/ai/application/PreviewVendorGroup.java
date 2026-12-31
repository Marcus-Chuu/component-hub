package com.company.componenthub.ai.application;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 同一 npm 包的多个导入共用一次 esbuild 构建，沙箱按完整导入路径读取命名空间。 */
record PreviewVendorGroup(String name, List<String> entries) {
    private static final int MAX_ENTRIES = 64;

    static List<PreviewVendorGroup> group(List<String> specifiers) {
        Map<String, List<String>> packages = new LinkedHashMap<>();
        for (String specifier : specifiers) {
            packages.computeIfAbsent(RepositoryImportGraph.packageName(specifier), k -> new ArrayList<>()).add(specifier);
        }
        return packages.entrySet().stream().map(e -> new PreviewVendorGroup(e.getKey(), List.copyOf(e.getValue()))).toList();
    }

    /** 限制单个包的入口数，避免通过大量子路径绕开构建资源上限。 */
    String source() throws IOException {
        if (entries.size() > MAX_ENTRIES) throw new IOException("同一依赖的导入路径超过 " + MAX_ENTRIES + " 个");
        StringBuilder source = new StringBuilder();
        StringBuilder routes = new StringBuilder("export const __componentHubPreviewEntries = {\n");
        for (int i = 0; i < entries.size(); i++) {
            String entry = entries.get(i);
            if (!entry.matches("[A-Za-z0-9@_~.-]+(?:/[A-Za-z0-9@_~.+-]+)*") || List.of(entry.split("/")).contains("..")) {
                throw new IOException("不支持的依赖路径：" + entry);
            }
            if (entries.size() == 1) return PreviewVendorBundler.bundleSource(entry);
            source.append("import * as entry").append(i).append(" from '").append(entry).append("'\n");
            routes.append("['").append(entry).append("']: entry").append(i).append(",\n");
        }
        return source.append(routes).append("}\n").toString();
    }

    String key() {
        return PreviewVendorBundler.vendorKey(entries.size() == 1 ? entries.getFirst() : name);
    }
}
