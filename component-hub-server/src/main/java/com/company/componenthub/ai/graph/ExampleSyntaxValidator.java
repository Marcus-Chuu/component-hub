package com.company.componenthub.ai.graph;

import com.company.componenthub.ai.application.PreviewBundleProperties;
import com.company.componenthub.ai.application.PreviewCommandRunner;
import com.company.componenthub.ai.dto.AiDtos;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
 * description : 示例代码语法校验器；优先使用 `@vue/compiler-sfc` 编译校验 Vue/React 示例，Node 工具不可用时自动退化为纯 Java 基础结构校验
 */
@Component
public class ExampleSyntaxValidator {
    private static final Logger log = LoggerFactory.getLogger(ExampleSyntaxValidator.class);
    private static final Duration VALIDATE_TIMEOUT = Duration.ofSeconds(10);
    private static final String SCRIPT_RESOURCE = "/preview/example-validator.cjs";

    private final PreviewBundleProperties properties;
    private final PreviewCommandRunner runner;
    private final ObjectMapper json;

    @Autowired
    public ExampleSyntaxValidator(
            PreviewBundleProperties properties,
            PreviewCommandRunner runner,
            ObjectMapper json
    ) {
        this.properties = properties;
        this.runner = runner;
        this.json = json;
    }

    /**
     * description : 创建仅使用纯 Java 基础校验的轻量实例（供不注入 Spring 外部进程的单测使用）
     *
     * @return 纯 Java 校验器实例
     */
    public static ExampleSyntaxValidator javaOnly() {
        return new ExampleSyntaxValidator(null, null, null);
    }

    /**
     * description : 校验草稿中的所有示例代码，返回每条不通过项的问题描述列表
     *
     * @param examples 示例草稿列表
     * @return 问题列表（空表示全部校验通过或无可校验示例）
     */
    public List<String> validate(List<AiDtos.ExampleDraft> examples) {
        if (examples == null || examples.isEmpty()) {
            return List.of();
        }
        if (properties != null && runner != null && json != null
                && properties.getNodeExecutable() != null && !properties.getNodeExecutable().isBlank()) {
            try {
                return validateWithNodeCompiler(examples);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                log.debug("示例编译校验被中断，降级为纯 Java 结构校验");
            } catch (Exception exception) {
                log.debug("Node 示例编译器不可用或失败，自动降级为纯 Java 结构校验：{}", exception.getMessage());
            }
        }
        return validateBasicStructure(examples);
    }

    private List<String> validateWithNodeCompiler(List<AiDtos.ExampleDraft> examples)
            throws IOException, InterruptedException {
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("component-hub-example-val-");
            Path script = tempDir.resolve("example-validator.cjs");
            try (var resource = ExampleSyntaxValidator.class.getResourceAsStream(SCRIPT_RESOURCE)) {
                if (resource == null) {
                    throw new IOException("缺少内置示例校验脚本 " + SCRIPT_RESOURCE);
                }
                Files.copy(resource, script);
            }
            Path stdinFile = tempDir.resolve("input.json");
            Path stdoutFile = tempDir.resolve("output.json");
            Path stderrFile = tempDir.resolve("error.log");

            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("toolDirectory", resolveToolDirectory());
            payload.put("examples", examples.stream().map(ex -> Map.of(
                    "title", ex.title() == null ? "" : ex.title(),
                    "framework", ex.framework() == null ? "VUE3" : ex.framework(),
                    "sourceCode", ex.sourceCode() == null ? "" : ex.sourceCode()
            )).toList());
            Files.writeString(stdinFile, json.writeValueAsString(payload), StandardCharsets.UTF_8);

            int exit = runner.run(
                    List.of(properties.getNodeExecutable(), script.toString()),
                    tempDir,
                    stdinFile,
                    stdoutFile,
                    stderrFile,
                    VALIDATE_TIMEOUT
            );
            if (exit != 0) {
                String err = Files.exists(stderrFile) ? Files.readString(stderrFile, StandardCharsets.UTF_8) : "";
                throw new IOException("example-validator exited with " + exit + (err.isBlank() ? "" : ": " + err.strip()));
            }
            JsonNode root = json.readTree(Files.readString(stdoutFile, StandardCharsets.UTF_8));
            List<String> issues = new ArrayList<>();
            for (JsonNode item : root.path("results")) {
                if (!item.path("valid").asBoolean(true)) {
                    String title = item.path("title").asText("示例 #" + (item.path("index").asInt(0) + 1));
                    List<String> errs = new ArrayList<>();
                    item.path("errors").forEach(e -> errs.add(e.asText()));
                    issues.add("[" + title + "] " + String.join("; ", errs));
                }
            }
            return List.copyOf(issues);
        } finally {
            cleanupTempDir(tempDir);
        }
    }

    List<String> validateBasicStructure(List<AiDtos.ExampleDraft> examples) {
        List<String> issues = new ArrayList<>();
        for (int i = 0; i < examples.size(); i++) {
            AiDtos.ExampleDraft ex = examples.get(i);
            String title = ex.title() == null || ex.title().isBlank() ? "示例 #" + (i + 1) : ex.title();
            String code = ex.sourceCode() == null ? "" : ex.sourceCode().trim();
            if (code.isBlank()) {
                issues.add("[" + title + "] 示例代码为空");
                continue;
            }
            String framework = ex.framework() == null ? "VUE3" : ex.framework().toUpperCase(Locale.ROOT);
            if (!framework.startsWith("REACT")) {
                boolean hasOpenTpl = code.contains("<template");
                boolean hasCloseTpl = code.contains("</template>");
                if (hasOpenTpl != hasCloseTpl) {
                    issues.add("[" + title + "] <template> 标签未成对闭合");
                }
                boolean hasOpenScript = code.contains("<script");
                boolean hasCloseScript = code.contains("</script>");
                if (hasOpenScript != hasCloseScript) {
                    issues.add("[" + title + "] <script> 标签未成对闭合");
                }
            }
        }
        return List.copyOf(issues);
    }

    private String resolveToolDirectory() {
        return properties.resolvedStyleToolDirectory();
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
