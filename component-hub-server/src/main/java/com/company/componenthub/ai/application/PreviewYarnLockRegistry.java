package com.company.componenthub.ai.application;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.regex.Pattern;

/** Align Classic Yarn's pinned npm downloads with the build registry; the caller restores its input snapshot. */
final class PreviewYarnLockRegistry {
    private static final Pattern HEADER = Pattern.compile("(?m)^([^\\s#][^\\r\\n]*):\\r?$");
    private static final Pattern SELECTOR = Pattern.compile("(?:\"([^\"]+)\"|([^,\\s\"]+))(?:,\\s*|$)");
    private static final Pattern PACKAGE = Pattern.compile("^((?:@[A-Za-z0-9_.-]+/)?[A-Za-z0-9_.-]+)@(.+)$");
    private static final Pattern VERSION = Pattern.compile("(?m)^  version \"([A-Za-z0-9.+-]+)\"\\r?$");
    private static final Pattern RESOLVED = Pattern.compile("(?m)^(  resolved \")([^\"\\r\\n]+)(\"[^\\r\\n]*)\\r?$");
    private static final Pattern RANGE = Pattern.compile("[A-Za-z0-9_.*^~<>=|+ -]+");

    /** Only non-frozen Classic Yarn commands qualify. No network requests or package-version resolution. */
    static int align(Path root, List<String> command) throws IOException {
        URI registry = PreviewInstallPlan.classicYarnRegistry(command);
        Path lock = root.resolve("yarn.lock");
        if (registry == null || !Files.isRegularFile(lock, LinkOption.NOFOLLOW_LINKS)) return 0;
        if (Files.size(lock) > 16 * 1024 * 1024) throw new IOException("依赖配置超过 16MB：yarn.lock");
        String source = Files.readString(lock, StandardCharsets.UTF_8);
        var entries = HEADER.matcher(source).results().toList();
        var result = new StringBuilder(source.length());
        int cursor = 0;
        int changed = 0;
        for (int index = 0; index < entries.size(); index++) {
            var entry = entries.get(index);
            int end = index + 1 < entries.size() ? entries.get(index + 1).start() : source.length();
            String body = source.substring(entry.end(), end);
            String name = packageName(entry.group(1));
            var version = VERSION.matcher(body);
            var resolved = RESOLVED.matcher(body);
            String replacement = name != null && version.find() && resolved.find()
                    ? target(registry, name, version.group(1), resolved.group(2)) : null;
            result.append(source, cursor, entry.end());
            if (replacement != null && !replacement.equals(resolved.group(2))) {
                result.append(body, 0, resolved.start(2)).append(replacement).append(body, resolved.end(2), body.length());
                changed++;
            } else result.append(body);
            cursor = end;
        }
        result.append(source, cursor, source.length());
        if (changed > 0) Files.writeString(lock, result, StandardCharsets.UTF_8,
                StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING, LinkOption.NOFOLLOW_LINKS);
        return changed;
    }

    /** Accept npm ranges/tags and npm aliases; all grouped selectors must identify the same real package. */
    private static String packageName(String header) {
        var selectors = SELECTOR.matcher(header);
        String name = null;
        int cursor = 0;
        while (selectors.find()) {
            if (selectors.start() != cursor) return null;
            cursor = selectors.end();
            var descriptor = PACKAGE.matcher(selectors.group(1) != null ? selectors.group(1) : selectors.group(2));
            if (!descriptor.matches()) return null;
            String candidate = descriptor.group(1);
            String range = descriptor.group(2);
            if (range.startsWith("npm:")) {
                var alias = PACKAGE.matcher(range.substring(4));
                if (!alias.matches()) return null;
                candidate = alias.group(1);
                range = alias.group(2);
            }
            if (!RANGE.matcher(range).matches() || name != null && !name.equals(candidate)) return null;
            name = candidate;
        }
        return cursor == header.length() ? name : null;
    }

    /** Require the canonical npm tarball suffix before replacing an old registry prefix, including its path. */
    private static String target(URI registry, String name, String version, String resolved) {
        try {
            URI original = URI.create(resolved);
            String filename = name.substring(name.lastIndexOf('/') + 1) + "-" + version + ".tgz";
            String suffix = name + "/-/" + filename;
            if (!("http".equals(original.getScheme()) || "https".equals(original.getScheme())) || original.getHost() == null
                    || original.getUserInfo() != null || original.getRawQuery() != null
                    || !original.getPath().endsWith("/" + suffix)
                    || original.getRawFragment() != null && !original.getRawFragment().matches("[A-Fa-f0-9]{40}")) return null;
            return registry.toASCIIString().replaceAll("/+$", "") + "/" + suffix
                    + (original.getRawFragment() == null ? "" : "#" + original.getRawFragment());
        } catch (IllegalArgumentException ignored) { return null; }
    }
}
