package com.company.componenthub.ai.extraction;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * description : 将 `RepositoryImportGraph` 生成的 `--- relative/path ---` 打包文本拆分为入口文件与辅助依赖源码
 */
final class SourceContextSplitter {
    private static final Pattern HEADER_PATTERN = Pattern.compile("(?m)^---\\s+(.+?)\\s+---\\R");

    private SourceContextSplitter() {
    }

    static SplitResult split(String sourceName, String context) {
        String text = context == null ? "" : context;
        if (text.isBlank()) {
            return new SplitResult("", List.of());
        }
        Matcher matcher = HEADER_PATTERN.matcher(text);
        if (!matcher.find()) {
            return new SplitResult(text, List.of());
        }
        List<AuxiliarySource> sections = new ArrayList<>();
        int contentStart = matcher.end();
        String currentPath = matcher.group(1).trim();
        while (matcher.find()) {
            sections.add(new AuxiliarySource(currentPath, text.substring(contentStart, matcher.start()).trim()));
            currentPath = matcher.group(1).trim();
            contentStart = matcher.end();
        }
        sections.add(new AuxiliarySource(currentPath, text.substring(contentStart).trim()));

        if (sections.isEmpty()) {
            return new SplitResult(text, List.of());
        }
        String normalizedSource = normalize(sourceName);
        AuxiliarySource entry = sections.get(0);
        for (AuxiliarySource candidate : sections) {
            String candidatePath = normalize(candidate.path());
            if (!normalizedSource.isBlank()
                    && (candidatePath.equals(normalizedSource) || candidatePath.endsWith("/" + normalizedSource))) {
                entry = candidate;
                break;
            }
        }
        List<AuxiliarySource> auxiliary = new ArrayList<>();
        for (AuxiliarySource candidate : sections) {
            if (candidate != entry) {
                auxiliary.add(candidate);
            }
        }
        return new SplitResult(entry.content(), List.copyOf(auxiliary));
    }

    private static String normalize(String path) {
        return path == null ? "" : path.replace('\\', '/').trim();
    }

    record AuxiliarySource(String path, String content) {
    }

    record SplitResult(String entrySource, List<AuxiliarySource> auxiliarySources) {
    }
}
