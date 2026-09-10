package com.company.componenthub.ai.application;

import com.company.componenthub.ai.dto.AiDtos;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * description : 模型不可用时使用的规则组件文档解析器
 */
@Component
public class RuleDraftParser {
    /**
     * 属性声明匹配（propName: type 形式）
     */
    private static final Pattern PROP = Pattern.compile("(?m)^\\s*([A-Za-z_$][\\w$-]*)\\s*[?:]?\\s*:\\s*([^,;\\n}]+)");

    /**
     * emit 事件名匹配
     */
    private static final Pattern EMIT = Pattern.compile("(?:emit\\(['\"]|['\"])([A-Za-z_$][\\w$-]*)");

    /**
     * description : 从源码提取基础组件草稿
     *
     * @param sourceName 来源名称
     * @param componentType 组件类型
     * @param content 源码
     * @return 草稿
     */
    public AiDtos.ComponentDraft parse(String sourceName, String componentType, String content) {
        String code = cleanCode(sourceName);
        String name = code + (componentType != null && componentType.equalsIgnoreCase("BUSINESS") ? " 业务组件" : " 组件");
        List<AiDtos.PropDraft> props = new ArrayList<>();
        Matcher propMatcher = PROP.matcher(content);
        int order = 10;
        while (propMatcher.find() && props.size() < 20) {
            String propName = propMatcher.group(1);
            if (List.of("const", "let", "var", "function", "return", "import", "export").contains(propName)) continue;
            props.add(new AiDtos.PropDraft(propName, "规则解析识别，请人工确认", normalizeType(propMatcher.group(2)),
                    "", false, "", "v1.0.0", order));
            order += 10;
        }
        List<AiDtos.EventDraft> events = new ArrayList<>();
        Matcher eventMatcher = EMIT.matcher(content);
        order = 10;
        while (eventMatcher.find() && events.size() < 20) {
            String eventName = eventMatcher.group(1);
            if (events.stream().noneMatch(item -> item.name().equals(eventName))) {
                events.add(new AiDtos.EventDraft(eventName, "规则解析识别，请人工确认", "", "组件触发时", "void", "v1.0.0", order));
                order += 10;
            }
        }
        String snippet = content.length() > 8000 ? content.substring(0, 8000) : content;
        AiDtos.ExampleDraft example = new AiDtos.ExampleDraft("来源代码", framework(sourceName),
                "从解析来源提取的代码片段，请整理为可复用示例。", snippet, 10);
        return new AiDtos.ComponentDraft(name, code, componentType == null ? "BASE" : componentType.toUpperCase(Locale.ROOT),
                "由规则解析生成的组件说明草稿。", "请根据实际使用场景补充使用说明。",
                List.of("规则解析", code), props, events, List.of(example));
    }

    /**
     * description : 从文件名生成合法组件编码
     *
     * @param sourceName 来源名称
     * @return 组件编码
     */
    private String cleanCode(String sourceName) {
        String file = sourceName == null ? "Component" : sourceName.replace('\\', '/');
        file = file.substring(file.lastIndexOf('/') + 1);
        int dot = file.indexOf('.');
        if (dot > 0) file = file.substring(0, dot);
        if (file.equalsIgnoreCase("index") || file.isBlank()) file = "Component";
        String cleaned = file.replaceAll("[^A-Za-z0-9_-]", "");
        return cleaned.isBlank() ? "Component" : Character.toUpperCase(cleaned.charAt(0)) + cleaned.substring(1);
    }

    /**
     * description : 规范化 TypeScript 类型文本
     *
     * @param raw 原始文本
     * @return 类型
     */
    private String normalizeType(String raw) {
        String value = raw.trim().replaceAll("[<>]", "");
        return value.length() > 120 ? value.substring(0, 120) : value;
    }

    /**
     * description : 根据文件名识别示例框架
     *
     * @param name 文件名
     * @return 框架
     */
    private String framework(String name) {
        String lower = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".tsx") || lower.endsWith(".jsx") ? "REACT" : "VUE3";
    }
}
