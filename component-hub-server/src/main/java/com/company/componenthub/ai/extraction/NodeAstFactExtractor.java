package com.company.componenthub.ai.extraction;

import com.company.componenthub.ai.application.PreviewBundleProperties;
import com.company.componenthub.ai.application.PreviewCommandRunner;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * description : 受控 Node AST 事实提取器，优先调用内置 `ast-extractor.cjs` + `@vue/compiler-sfc` 解析准确 AST，不可用或失败时自动降级为纯 Java 静态提取器
 */
@Component
@Primary
public class NodeAstFactExtractor implements ComponentFactExtractor {
    private static final Logger log = LoggerFactory.getLogger(NodeAstFactExtractor.class);
    private static final Duration EXTRACT_TIMEOUT = Duration.ofSeconds(10);
    private static final String SCRIPT_RESOURCE = "/preview/ast-extractor.cjs";

    private final PreviewBundleProperties properties;
    private final PreviewCommandRunner runner;
    private final ObjectMapper json;
    private final JavaStaticFactExtractor fallback;

    public NodeAstFactExtractor(
            PreviewBundleProperties properties,
            PreviewCommandRunner runner,
            ObjectMapper json,
            JavaStaticFactExtractor fallback
    ) {
        this.properties = properties;
        this.runner = runner;
        this.json = json;
        this.fallback = fallback;
    }

    @Override
    public ComponentFacts extract(String sourceName, String context) {
        if (context == null || context.isBlank()) {
            return ComponentFacts.empty();
        }
        SourceContextSplitter.SplitResult split = SourceContextSplitter.split(sourceName, context);
        if (!looksEligibleForAst(sourceName, split.entrySource())) {
            return ComponentFacts.empty();
        }
        if (properties.getNodeExecutable() == null || properties.getNodeExecutable().isBlank()) {
            return fallback.extract(sourceName, context);
        }
        try {
            ComponentFacts astFacts = invokeNodeAstExtractor(sourceName, split);
            if (!astFacts.isEmpty()) {
                return astFacts;
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            log.debug("AST 提取被中断，降级为纯 Java 静态提取：source={}", sourceName);
        } catch (Exception exception) {
            log.debug("Node AST 提取不可用或失败，自动降级为纯 Java 静态提取：source={}, reason={}",
                    sourceName, exception.getMessage());
        }
        return fallback.extract(sourceName, context);
    }

    private ComponentFacts invokeNodeAstExtractor(String sourceName, SourceContextSplitter.SplitResult split)
            throws IOException, InterruptedException {
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("component-hub-ast-");
            Path script = tempDir.resolve("ast-extractor.cjs");
            try (var resource = NodeAstFactExtractor.class.getResourceAsStream(SCRIPT_RESOURCE)) {
                if (resource == null) {
                    throw new IOException("缺少内置 AST 提取脚本 " + SCRIPT_RESOURCE);
                }
                Files.copy(resource, script);
            }
            Path stdinFile = tempDir.resolve("input.json");
            Path stdoutFile = tempDir.resolve("output.json");
            Path stderrFile = tempDir.resolve("error.log");

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("toolDirectory", resolveToolDirectory());
            payload.put("sourceName", normalizeSourceName(sourceName));
            payload.put("source", split.entrySource());
            payload.put("auxiliarySources", split.auxiliarySources().stream()
                    .map(aux -> Map.of("path", aux.path(), "content", aux.content()))
                    .toList());
            Files.writeString(stdinFile, json.writeValueAsString(payload), StandardCharsets.UTF_8);

            int exit = runner.run(
                    List.of(properties.getNodeExecutable(), script.toString()),
                    tempDir,
                    stdinFile,
                    stdoutFile,
                    stderrFile,
                    EXTRACT_TIMEOUT
            );
            if (exit != 0) {
                String err = Files.exists(stderrFile) ? Files.readString(stderrFile, StandardCharsets.UTF_8) : "";
                throw new IOException("ast-extractor exited with " + exit + (err.isBlank() ? "" : ": " + err.strip()));
            }
            String out = Files.exists(stdoutFile) ? Files.readString(stdoutFile, StandardCharsets.UTF_8) : "";
            return parseAstResponse(json.readTree(out));
        } finally {
            cleanupTempDir(tempDir);
        }
    }

    private ComponentFacts parseAstResponse(JsonNode root) {
        if (root == null || root.isMissingNode()) {
            return ComponentFacts.empty();
        }
        String framework = root.path("framework").asText("");
        List<ComponentFacts.PropFact> props = new ArrayList<>();
        for (JsonNode node : root.path("props")) {
            props.add(new ComponentFacts.PropFact(
                    node.path("name").asText(""),
                    node.path("dataType").asText("unknown"),
                    node.path("required").asBoolean(false),
                    node.path("defaultValue").asText(""),
                    node.path("optionalValues").asText("")
            ));
        }
        List<ComponentFacts.EventFact> events = new ArrayList<>();
        for (JsonNode node : root.path("events")) {
            events.add(new ComponentFacts.EventFact(
                    node.path("name").asText(""),
                    node.path("callbackParams").asText(""),
                    node.path("returnType").asText("void")
            ));
        }
        List<ComponentFacts.SlotFact> slots = new ArrayList<>();
        for (JsonNode node : root.path("slots")) {
            slots.add(new ComponentFacts.SlotFact(
                    node.path("name").asText("default"),
                    node.path("slotProps").asText("")
            ));
        }
        List<ComponentFacts.MethodFact> methods = new ArrayList<>();
        for (JsonNode node : root.path("methods")) {
            String name = node.isTextual() ? node.asText("") : node.path("name").asText("");
            if (!name.isBlank()) {
                methods.add(new ComponentFacts.MethodFact(name, "", "void"));
            }
        }
        List<ComponentFacts.CssVarFact> cssVars = new ArrayList<>();
        for (JsonNode node : root.path("cssVariables")) {
            cssVars.add(new ComponentFacts.CssVarFact(
                    node.path("name").asText(""),
                    node.path("defaultValue").asText("")
            ));
        }
        List<String> deps = new ArrayList<>();
        for (JsonNode node : root.path("dependencies")) {
            String dep = node.asText("");
            if (!dep.isBlank()) {
                deps.add(dep);
            }
        }
        return new ComponentFacts(framework, props, events, slots, methods, cssVars, deps, "NODE_AST");
    }

    private String resolveToolDirectory() {
        return properties.resolvedStyleToolDirectory();
    }

    private static String normalizeSourceName(String sourceName) {
        if (sourceName == null || sourceName.isBlank()) {
            return "Component.vue";
        }
        String lower = sourceName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".vue") || lower.endsWith(".tsx") || lower.endsWith(".jsx")) {
            return sourceName;
        }
        return sourceName + ".vue";
    }

    private static boolean looksEligibleForAst(String sourceName, String entrySource) {
        if (entrySource == null || entrySource.isBlank()) {
            return false;
        }
        String lowerName = sourceName == null ? "" : sourceName.toLowerCase(Locale.ROOT);
        boolean knownExt = lowerName.endsWith(".vue") || lowerName.endsWith(".tsx") || lowerName.endsWith(".jsx");
        boolean hasCodeMarkers = entrySource.contains("<template")
                || entrySource.contains("<script")
                || entrySource.contains("defineProps")
                || entrySource.contains("defineComponent")
                || entrySource.contains("export ")
                || entrySource.contains("import ")
                || entrySource.contains("interface ");
        return hasCodeMarkers && (knownExt || entrySource.contains("<template") || entrySource.contains("export "));
    }

    private static void cleanupTempDir(Path tempDir) {
        if (tempDir == null) {
            return;
        }
        try (var walk = Files.walk(tempDir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Best-effort temp cleanup.
                }
            });
        } catch (IOException ignored) {
            // Best-effort temp cleanup.
        }
    }
}
