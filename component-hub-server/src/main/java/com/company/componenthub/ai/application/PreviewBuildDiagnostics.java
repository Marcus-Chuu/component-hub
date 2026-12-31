package com.company.componenthub.ai.application;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/** Persist bounded, redacted command output instead of only the tail of npm usage text. */
final class PreviewBuildDiagnostics {
    private static final int MAX_LOG_BYTES = 8 * 1024 * 1024;
    static String redact(String value) {
        if (value == null) return "";
        return value.replaceAll("(?i)Bearer\\s+[A-Za-z0-9._~+/-]+=*", "Bearer [REDACTED]")
                .replaceAll("(?i)(https?://)[^\\s/@]+@", "$1[REDACTED]@")
                .replaceAll("(?i)([?&](?:token|password|auth|api[_-]?key)=)[^&\\s]+", "$1[REDACTED]")
                .replaceAll("(?i)((?:_authToken|_auth|password|authorization|token|api[_-]?key)\\s*[=:]\\s*)[^\\s,;]+", "$1[REDACTED]");
    }
    static String read(Path file) {
        try {
            if (!Files.isRegularFile(file)) return "";
            try (var stream = Files.newInputStream(file)) {
                return new String(stream.readNBytes(MAX_LOG_BYTES), StandardCharsets.UTF_8)
                        + (Files.size(file) > MAX_LOG_BYTES ? "\n[日志超过 8MB，后续输出省略]" : "");
            }
        } catch (IOException exception) { return "[无法读取命令输出：" + exception.getClass().getSimpleName() + "]"; }
    }
    static String summary(String output) {
        String clean = redact(output).strip();
        if (clean.isEmpty()) return "命令未输出错误详情";
        return clean.length() <= 1400 ? clean : clean.substring(0, 1100) + "\n...\n" + clean.substring(clean.length() - 300);
    }
    /** Installation warnings are often much longer than the one fatal Yarn/npm error. */
    static String installationSummary(String output) {
        String clean = redact(output).replaceAll("\\u001B\\[[0-9;]*[A-Za-z]", "");
        var yarnLock = java.util.regex.Pattern.compile("(?i)(?:error\\s+)?Your lockfile needs to be updated[^\\r\\n]*").matcher(clean);
        if (yarnLock.find()) {
            String error = yarnLock.group().strip();
            return error.length() > 500 ? error.substring(0, 500) + "…" : error;
        }
        List<String> errors = clean.lines().map(String::strip)
                .filter(line -> line.matches("(?i)^(?:npm\\s+(?:error|ERR!)|error\\b|ERR_[A-Z_]+|YN00(?:01|28|41)).*"))
                .filter(line -> !line.matches("(?i)npm\\s+(?:error|ERR!)\\s+(?:help|usage)\\b.*"))
                .distinct().limit(6).map(line -> line.length() > 400 ? line.substring(0, 400) + "…" : line).toList();
        return errors.isEmpty() ? summary(clean) : summary(String.join("\n", errors));
    }
    static boolean isEngineMismatch(String output) {
        if (output == null || output.isBlank()) return false;
        String lower = output.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("ebadengine")
                || lower.contains("unsupported engine")
                || lower.contains("engine \"node\"")
                || lower.contains("incompatible with this module");
    }
    static boolean isTarballNotFound(String output) {
        String lower = output.toLowerCase(java.util.Locale.ROOT);
        // A registry port/path may itself contain 404, 401 or 403. Match response status,
        // not arbitrary URL digits, before deciding to retry dependency resolution.
        String statusPrefix = "(?:http(?:/\\d(?:\\.\\d)?)?\\s+|(?:status(?:\\s*code)?|request failed)\\W{0,12})";
        boolean notFound = java.util.regex.Pattern.compile("\\be404\\b|\\b404\\s+not\\s*found\\b|" + statusPrefix + "404\\b").matcher(lower).find();
        boolean authFailure = java.util.regex.Pattern.compile("\\be40[13]\\b|\\bunauthorized\\b|\\bforbidden\\b|" + statusPrefix + "40[13]\\b").matcher(lower).find();
        return notFound && (lower.contains(".tgz") || lower.contains("tarball")) && !authFailure;
    }
    static String hint(String output) {
        String lower = output.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("eusage") || lower.contains("outdated_lockfile") || lower.contains("yn0028")
                || lower.contains("your lockfile needs to be updated")
                || lower.contains("not in sync") || lower.contains("can only install packages")) {
            return "锁文件缺失、版本不兼容或与 package.json 不一致；请用仓库规定的包管理器更新并提交锁文件。"
                    + "仅可丢弃预览工作区可显式关闭 strict-lockfile；不会自动删除锁文件或降级重试。";
        }
        if (lower.contains("eresolve") || lower.contains("peer dep")) return "依赖/peerDependencies 冲突；请保持生成锁文件时的包管理器版本及 .npmrc 设置，不会自动使用 --force。";
        if (lower.contains("e401") || lower.contains("e403") || lower.contains("unauthorized") || lower.contains("yn0041")) return "私有源认证失败；检查受控 npm-userconfig（Yarn 2+ 使用 .yarnrc.yml）。";
        if (isTarballNotFound(output)) return "依赖压缩包下载地址返回 404：可能是锁文件 resolved 地址已失效，也可能是当前内网源缺包、版本未同步或权限以 404 隐藏。"
                + "请用同一内网源查询对应包版本的 dist.tarball 并验证下载；若重新解析仍 404，需要仓库管理员补齐该版本或修复网关，不能靠关闭冻结校验解决。";
        if (lower.contains("e404") || lower.contains("404 not found") || lower.contains("not found")) return "检查内网源中的包名、版本、scope 源配置及访问权限。";
        if (lower.contains("enotfound") || lower.contains("eai_again") || lower.contains("etimedout") || lower.contains("certificate")) return "检查日志中实际下载地址的 DNS、网络和证书，以及配置的内网源是否可达。"
                + "Yarn 1 非严格模式会对齐标准 npm 锁定地址；Git、自定义或带认证参数的下载地址仍需在源仓库修正。";
        if (lower.contains("eperm") || lower.contains("eacces")) return "检查构建账号对工作目录和 cache-directory 的写权限，以及文件占用。";
        if (lower.contains("ebadengine") || lower.contains("unsupported engine")) return "Node.js 或包管理器版本不满足仓库 engines 要求，请更新隔离构建工具链。";
        if (lower.contains("unknown option") || lower.contains("unsupported option")) return "当前包管理器版本不匹配仓库声明，或自定义命令参数不适用；请按 packageManager 安装工具链并清空 install-command。";
        if (lower.contains("enoent")) return "仓库缺少安装需要的文件；检查 package.json 和本地 file:/link: 依赖是否随仓库完整提交。";
        return "查看日志中的首个错误，并确认 Node.js/包管理器版本及本地 file:/workspace 依赖完整。";
    }
    static Path persist(PreviewBundleProperties properties, Path work, String phase, List<String> command,
                        String status, String stdout, String stderr) throws IOException {
        String key;
        try {
            key = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(work.toString().getBytes(StandardCharsets.UTF_8))).substring(0, 16);
        } catch (NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
        Path directory = Path.of(properties.getLogDirectory()).toAbsolutePath().normalize().resolve(key);
        Files.createDirectories(directory);
        // One latest log per phase/package: bounded retention, no package credentials in normal service logs.
        Path file = directory.resolve(phase + ".log");
        Files.writeString(file, redact("directory: " + work + "\ncommand: " + String.join(" ", command)
                + "\nstatus: " + status + "\n--- stdout ---\n" + stdout + "\n--- stderr ---\n" + stderr), StandardCharsets.UTF_8);
        return file;
    }
}
