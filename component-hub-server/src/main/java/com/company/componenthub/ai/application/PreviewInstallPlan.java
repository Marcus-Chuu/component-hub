package com.company.componenthub.ai.application;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Deterministic package-manager planning. No shell, lifecycle scripts or silent lockfile fallback. */
final class PreviewInstallPlan {
    private static final Set<String> MANAGERS = Set.of("npm", "pnpm", "yarn");
    record Plan(List<String> command, String manager) { }

    static Plan create(Path root, PreviewBundleProperties properties) throws IOException {
        JsonNode manifest = PreviewRepositoryLayout.manifest(root);
        String declared = manifest.path("packageManager").asText("");
        if (declared.isBlank()) {
            JsonNode engine = manifest.path("devEngines").path("packageManager");
            declared = engine.path("name").asText("");
            String version = engine.path("version").asText("");
            if (!declared.isBlank() && !version.isBlank()) declared += "@" + version;
        }
        String manager = declared.split("@", 2)[0];
        if (!manager.isBlank() && !MANAGERS.contains(manager)) {
            throw new IOException("仓库声明的包管理器暂不支持：" + manager + "；支持 npm、pnpm、Yarn");
        }
        List<String> locked = new ArrayList<>();
        if (npmLock(root)) locked.add("npm");
        if (Files.isRegularFile(root.resolve("pnpm-lock.yaml"))) locked.add("pnpm");
        if (Files.isRegularFile(root.resolve("yarn.lock"))) locked.add("yarn");
        if (manager.isBlank()) {
            if (locked.size() > 1) {
                if (properties.isStrictLockfile()) {
                    throw new IOException("仓库存在多种锁文件，请在 package.json 的 packageManager 明确选择：" + locked);
                }
                manager = selectRelaxedManager(root, manifest, locked, properties.getInstallCommand());
                LoggerFactory.getLogger(PreviewInstallPlan.class).info("非冻结预览检测到多种锁文件 {}，选择 {}，目录={}", locked, manager, root);
            } else {
                manager = locked.isEmpty() ? (Files.isRegularFile(root.resolve("pnpm-workspace.yaml")) ? "pnpm" : "npm") : locked.getFirst();
            }
        } else if (properties.isStrictLockfile() && !locked.isEmpty() && !locked.contains(manager)) {
            throw new IOException("packageManager 声明 " + manager + "，但锁文件属于 " + locked + "；请修正仓库配置");
        }
        List<String> command;
        if (!properties.getInstallCommand().isBlank()) {
            command = splitCommand(properties.getInstallCommand());
            if (command.isEmpty()) throw new IOException("自定义安装命令为空");
            String custom = managerName(command.getFirst());
            if (!custom.isEmpty()) {
                if ((!declared.isBlank() || !locked.isEmpty()) && !manager.equals(custom)) {
                    throw new IOException("自定义 install-command 使用 " + custom + "，仓库需要 " + manager
                            + "；请清空 install-command，改用 registry 配置内网源");
                }
                manager = custom;
            } else {
                throw new IOException("install-command 必须直接调用 npm、pnpm 或 yarn；不接受 shell/npx/corepack 包装命令");
            }
            if (command.size() < 2 || !Set.of("install", "i", "ci", "clean-install", "ic", "install-clean").contains(command.get(1))) {
                throw new IOException("install-command 仅允许依赖安装命令，不允许 exec/run 等命令");
            }
            // Compatibility with the old fixed 'npm ci --registry=...' deployment setting.
            if (manager.equals("npm") && Set.of("ci", "clean-install", "ic", "install-clean").contains(command.get(1))
                    && (!npmLock(root) || !properties.isStrictLockfile())) {
                command.set(1, "install");
            }
            if (!properties.isStrictLockfile()) {
                command.removeIf(arg -> arg.matches("--(?:frozen-lockfile|immutable)(?:=.*)?"));
                if (manager.equals("npm") && !command.contains("--package-lock=false")) command.add("--package-lock=false");
                if (manager.equals("pnpm") && !command.contains("--no-frozen-lockfile")) command.add("--no-frozen-lockfile");
            }
        } else {
            if (!Files.isRegularFile(root.resolve("package.json")) && !(manager.equals("pnpm") && Files.isRegularFile(root.resolve("pnpm-workspace.yaml")))) {
                throw new IOException("仓库安装目录没有 package.json，无法选择安装命令");
            }
            boolean strict = properties.isStrictLockfile();
            command = new ArrayList<>(List.of(manager, manager.equals("npm") && npmLock(root) && strict ? "ci" : "install"));
            if (manager.equals("npm")) {
                if (!strict) command.add("--package-lock=false");
                command.add("--no-audit");
                command.add("--no-fund");
            } else if (manager.equals("pnpm")) {
                command.add(strict && locked.contains("pnpm") ? "--frozen-lockfile" : "--no-frozen-lockfile");
            } else if (strict && locked.contains("yarn")) {
                command.add(modernYarn(root, declared) ? "--immutable" : "--frozen-lockfile");
            }
        }
        if (properties.isStrictLockfile() && manager.equals("npm") && npmLock(root)) {
            if (command.contains("--package-lock=false")) throw new IOException("strict-lockfile=true 与 --package-lock=false 冲突");
            if (Set.of("install", "i").contains(command.get(1))) command.set(1, "ci");
        }
        if (properties.isStrictLockfile() && manager.equals("pnpm") && locked.contains("pnpm")) {
            if (command.contains("--no-frozen-lockfile")) throw new IOException("strict-lockfile=true 与 --no-frozen-lockfile 冲突");
            if (!command.contains("--frozen-lockfile")) command.add("--frozen-lockfile");
        }
        if (manager.equals("yarn") && modernYarn(root, declared)) {
            command.removeIf(arg -> Set.of("--ignore-scripts", "--ignore-scripts=true", "--frozen-lockfile").contains(arg));
            if (properties.isStrictLockfile() && locked.contains("yarn") && !command.contains("--immutable")) command.add("--immutable");
            if (!locked.contains("yarn")) command.remove("--immutable");
        } else if (manager.equals("yarn") && properties.isStrictLockfile() && locked.contains("yarn") && !command.contains("--frozen-lockfile")) {
            command.add("--frozen-lockfile");
        }
        if (!properties.isStrictLockfile() && manager.equals("yarn") && !modernYarn(root, declared)) {
            // Yarn 1 can reuse valid entries and resolve missing ones without writing yarn.lock.
            if (!command.contains("--pure-lockfile")) command.add("--pure-lockfile");
            // Preview mode only bundles runtime modules; ignore transitive dev tool engine checks such as node-ipc.
            if (!command.contains("--ignore-engines")) command.add("--ignore-engines");
        }
        // Classic Yarn has a separate registry setting. Do not rely only on npm_config_registry
        // or the Berry-only YARN_NPM_REGISTRY_SERVER environment variable.
        if (manager.equals("yarn") && !modernYarn(root, declared) && !properties.getRegistry().isBlank()
                && command.stream().noneMatch(arg -> arg.equals("--registry") || arg.startsWith("--registry="))) {
            command.add("--registry");
            command.add(properties.getRegistry());
        }
        // This flag does not exist in modern Yarn; the runner disables scripts via YARN_ENABLE_SCRIPTS.
        if (!(manager.equals("yarn") && modernYarn(root, declared)) && !command.contains("--ignore-scripts")) command.add("--ignore-scripts");
        if (command.stream().anyMatch(arg -> arg.matches("(?i)--ignore-scripts=(false|0)")
                || arg.matches("(?i)--(enable-scripts|force)(=.*)?"))) {
            throw new IOException("预览构建不允许启用生命周期脚本或 --force");
        }
        if (command.stream().anyMatch(arg -> arg.matches(".*[&|<>`%\\r\\n].*") || arg.contains("$("))) {
            throw new IOException("install-command 不允许 shell 元字符或变量展开，请使用独立 registry/npm-userconfig 配置");
        }
        command.set(0, platformExecutable(command.getFirst()));
        return new Plan(List.copyOf(command), manager);
    }

    /** 非冻结模式仅在有对应锁文件的工具中选择，避免运行时探测和实际安装使用不同的包管理器。 */
    private static String selectRelaxedManager(Path root, JsonNode manifest, List<String> locked, String custom) throws IOException {
        List<String> command = splitCommand(custom);
        if (!command.isEmpty() && locked.contains(managerName(command.getFirst()))) return managerName(command.getFirst());
        if (locked.contains("pnpm") && Files.isRegularFile(root.resolve("pnpm-workspace.yaml"))) return "pnpm";
        if (locked.contains("yarn") && modernYarn(root, "")) return "yarn";
        var engines = locked.stream().filter(name -> manifest.path("engines").hasNonNull(name)).toList();
        if (engines.size() == 1) return engines.getFirst();
        // 旧 Vue 工程常同时提交 package-lock.json 和 Yarn 1 锁。无其他线索时按 npm、pnpm、Yarn 排序。
        return locked.getFirst();
    }

    static boolean npmLock(Path root) {
        return Files.isRegularFile(root.resolve("package-lock.json")) || Files.isRegularFile(root.resolve("npm-shrinkwrap.json"));
    }

    static List<String> retryWithoutClassicYarnLock(List<String> command, boolean strict, String output) {
        if (strict || command.isEmpty() || !managerName(command.getFirst()).equals("yarn")
                || !command.contains("--pure-lockfile") || command.contains("--no-lockfile")
                || classicYarnRegistry(command) == null
                || !PreviewBuildDiagnostics.isTarballNotFound(output)) return List.of();
        var retry = new ArrayList<>(command);
        retry.remove("--pure-lockfile");
        retry.add("--no-lockfile");
        return List.copyOf(retry);
    }

    /**
     * When single-runtime relaxed preview install fails due to Node/engine checks (often from devDependencies),
     * retry once installing only runtime dependencies. Multi-runtime mode leaves engine signals to the coordinator.
     */
    static List<String> retryProductionOnly(List<String> command, boolean strict, PreviewRuntimeContext runtime, String output) {
        if (strict || runtime != null || command.isEmpty() || !PreviewBuildDiagnostics.isEngineMismatch(output)) {
            return List.of();
        }
        String manager = managerName(command.getFirst());
        if (manager.isEmpty()) return List.of();
        if (command.stream().anyMatch(arg -> arg.equals("--production") || arg.startsWith("--production=")
                || arg.equals("--prod") || arg.equals("--omit=dev") || arg.startsWith("--omit="))) {
            return List.of();
        }
        var retry = new ArrayList<>(command);
        switch (manager) {
            case "npm" -> retry.add("--omit=dev");
            case "pnpm" -> retry.add("--prod");
            case "yarn" -> {
                // Modern Yarn install does not accept --production; only classic Yarn (using --pure-lockfile/--frozen-lockfile) does.
                if (!command.contains("--pure-lockfile") && !command.contains("--no-lockfile") && !command.contains("--ignore-engines")) {
                    return List.of();
                }
                retry.add("--production");
            }
            default -> { return List.of(); }
        }
        return List.copyOf(retry);
    }

    /** Read the actual Classic Yarn CLI registry, including custom commands; never guess a fallback source. */
    static java.net.URI classicYarnRegistry(List<String> command) {
        if (command.isEmpty() || !managerName(command.getFirst()).equals("yarn")
                || !command.contains("--pure-lockfile") || command.contains("--no-lockfile")
                || command.stream().anyMatch(arg -> arg.matches("--(?:frozen-lockfile|immutable)(?:=.*)?"))) return null;
        java.net.URI registry = null;
        for (int index = 0; index < command.size(); index++) {
            String argument = command.get(index);
            String value = argument.startsWith("--registry=") ? argument.substring("--registry=".length())
                    : argument.equals("--registry") && index + 1 < command.size() ? command.get(index + 1) : "";
            if (!argument.startsWith("--registry=") && !argument.equals("--registry")) continue;
            try {
                var uri = java.net.URI.create(value);
                if (("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) && uri.getHost() != null
                        && uri.getUserInfo() == null && uri.getQuery() == null && uri.getFragment() == null) registry = uri;
                else return null;
            } catch (IllegalArgumentException ignored) { return null; }
        }
        return registry;
    }

    private static boolean modernYarn(Path root, String declared) throws IOException {
        var version = java.util.regex.Pattern.compile("^yarn@[~^]?(\\d+)\\.").matcher(declared);
        if (version.find()) {
            try { return Integer.parseInt(version.group(1)) >= 2; }
            catch (NumberFormatException exception) { throw new IOException("无法识别 Yarn 主版本"); }
        }
        if (Files.isRegularFile(root.resolve(".yarnrc.yml"))) return true;
        Path lock = root.resolve("yarn.lock");
        if (!Files.isRegularFile(lock)) return false;
        try (var lines = Files.lines(lock)) { return lines.limit(30).anyMatch(line -> line.startsWith("__metadata:")); }
    }

    private static String managerName(String executable) {
        String name = executable.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT).replaceFirst("\\.(cmd|exe|bat)$", "");
        return MANAGERS.contains(name) ? name : "";
    }

    static String platformExecutable(String executable) {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) return executable;
        if (executable.toLowerCase(Locale.ROOT).matches(".*\\.(cmd|exe|bat)$")) return executable;
        if (!managerName(executable).isEmpty()) return executable + ".cmd";
        return executable;
    }

    /** Quotes group arguments; backslashes are literal (including Windows paths). Nothing is evaluated by a shell. */
    static List<String> splitCommand(String input) throws IOException {
        List<String> result = new ArrayList<>();
        StringBuilder token = new StringBuilder();
        char quote = 0;
        for (char c : input.toCharArray()) {
            if (quote != 0) {
                if (c == quote) quote = 0; else token.append(c);
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (Character.isWhitespace(c)) {
                if (!token.isEmpty()) { result.add(token.toString()); token.setLength(0); }
            } else token.append(c);
        }
        if (quote != 0) throw new IOException("install-command 引号未闭合");
        if (!token.isEmpty()) result.add(token.toString());
        return result;
    }
}
