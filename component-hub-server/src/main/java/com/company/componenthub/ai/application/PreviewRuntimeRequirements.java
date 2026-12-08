package com.company.componenthub.ai.application;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Reads data files only. No repository shell commands or JS configuration are evaluated. */
record PreviewRuntimeRequirements(String manager, List<String> managerRanges, List<String> nodeRanges) {
    static PreviewRuntimeRequirements inspect(Path repository, String entry, PreviewBundleProperties bundle) throws IOException {
        var context = PreviewRepositoryLayout.resolve(repository, entry);
        String manager = PreviewInstallPlan.create(context.installDirectory(), bundle).manager();
        var nodeRanges = new ArrayList<String>();
        var managerRanges = new ArrayList<String>();
        var directories = new java.util.LinkedHashSet<Path>();
        directories.add(context.packageDirectory());
        directories.add(context.installDirectory());
        for (Path directory : directories) {
            var manifest = PreviewRepositoryLayout.manifest(directory);
            add(nodeRanges, manifest.path("engines").path("node").asText(""));
            add(managerRanges, manifest.path("engines").path(manager).asText(""));
            String declared = manifest.path("packageManager").asText("");
            if (declared.isBlank()) {
                var engine = manifest.path("devEngines").path("packageManager");
                if (!engine.path("name").asText("").isBlank()) {
                    declared = engine.path("name").asText() + "@" + engine.path("version").asText("");
                }
            }
            if (!declared.isBlank()) {
                if (!declared.startsWith(manager + "@")) throw new IOException("子包与安装根目录的包管理器声明冲突");
                add(managerRanges, declared.substring(manager.length() + 1).split("\\+", 2)[0]);
            }
        }
        // Version files in the nearest directory take precedence over ancestors.
        for (Path directory = context.packageDirectory(); directory != null && directory.startsWith(repository); directory = directory.getParent()) {
            boolean found = false;
            for (String name : List.of(".nvmrc", ".node-version")) {
                Path file = directory.resolve(name);
                if (!Files.exists(file)) continue;
                if (!Files.isRegularFile(file) || Files.size(file) > 4096) throw new IOException("非法 Node 版本文件：" + name);
                String value = Files.readString(file).strip();
                if (value.isBlank() || value.length() > 128 || value.contains("\n")) throw new IOException("Node 版本文件应仅包含单行版本：" + name);
                add(nodeRanges, value);
                found = true;
            }
            if (found) break;
        }
        return new PreviewRuntimeRequirements(manager, List.copyOf(managerRanges), List.copyOf(nodeRanges));
    }

    boolean accepts(PreviewRuntimeContext runtime, List<String> aliases) throws IOException {
        boolean matches = manager.equals(runtime.manager());
        for (String range : nodeRanges) {
            if (range.startsWith("lts/") || java.util.Set.of("node", "stable").contains(range)) matches &= aliases.contains(range);
            else matches &= PreviewNodeRange.matches(runtime.nodeVersion(), range);
        }
        for (String range : managerRanges) matches &= PreviewNodeRange.matches(runtime.managerVersion(), range);
        return matches;
    }

    private static void add(List<String> values, String value) throws IOException {
        if (value.isBlank()) return;
        if (value.length() > 256) throw new IOException("运行环境版本声明超过长度限制");
        if (!values.contains(value.trim())) values.add(value.trim());
    }
}
