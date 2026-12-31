package com.company.componenthub.ai.application;

import com.company.componenthub.ai.dto.AiDtos;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;

/** 统一解析模型返回的组件草稿，并处理文本字段兼容及默认值，不执行模型调用或持久化。 */
public final class AiDraftCodec {
    private AiDraftCodec() { }
    /**
     * 清理模型代码块并反序列化组件草稿
     *
     * @param raw 原始响应
     * @param objectMapper JSON 映射器
     * @return 组件草稿
     */
    public static AiDtos.ComponentDraft readDraft(String raw, ObjectMapper objectMapper) throws JsonProcessingException {
        JsonNode root = readJson(raw, objectMapper);
        coerceTextField(root.path("props"), "optionalValues");
        coerceTextField(root.path("events"), "callbackParams");
        coerceTextField(root.path("slots"), "slotProps");
        coerceTextField(root.path("methods"), "methodParams");
        return objectMapper.treeToValue(root, AiDtos.ComponentDraft.class);
    }

    /** 统一清理模型 JSON 外层代码围栏，保留 JSON 解析异常供调用方决定失败或兜底。 */
    public static JsonNode readJson(String raw, ObjectMapper objectMapper) throws JsonProcessingException {
        String text = raw == null ? "" : raw.strip();
        if (text.startsWith("```")) {
            text = text.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
        }
        return objectMapper.readTree(text);
    }

    /**
     * 将模型返回的数组或对象字段兼容转换成文本
     *
     * @param rows 字段节点
     * @param fieldName 字段名
     */
    static void coerceTextField(JsonNode rows, String fieldName) {
        if (!rows.isArray()) return;
        for (JsonNode row : rows) {
            if (!(row instanceof ObjectNode objectRow)) continue;
            JsonNode value = objectRow.get(fieldName);
            if (value == null || value.isNull() || value.isTextual()) continue;
            if (value.isArray()) {
                List<String> items = new ArrayList<>();
                for (JsonNode item : value) {
                    items.add(item.isTextual() ? item.textValue() : item.toString());
                }
                objectRow.put(fieldName, String.join(", ", items));
            } else {
                objectRow.put(fieldName, value.isValueNode() ? value.asText() : value.toString());
            }
        }
    }

    /**
     * 补齐草稿默认值并约束组件类型
     *
     * @param draft 草稿
     * @param componentType 组件类型
     * @return 规范化草稿
     */
    public static AiDtos.ComponentDraft normalizeDraft(AiDtos.ComponentDraft draft, String componentType) {
        return new AiDtos.ComponentDraft(defaultString(draft.name(), "未命名组件"), defaultString(draft.code(), "Component"),
                normalizeComponentType(componentType),
                defaultString(draft.summary(), ""), defaultString(draft.usageGuide(), ""),
                defaultString(draft.accessibilityGuide(), ""), defaultString(draft.compatibilityGuide(), ""),
                draft.tags() == null ? List.of() : draft.tags(), draft.props() == null ? List.of() : draft.props(),
                draft.events() == null ? List.of() : draft.events(), draft.slots() == null ? List.of() : draft.slots(),
                draft.methods() == null ? List.of() : draft.methods(),
                draft.cssVariables() == null ? List.of() : draft.cssVariables(),
                draft.dependencies() == null ? List.of() : draft.dependencies(),
                draft.examples() == null ? List.of() : draft.examples(), draft.preview(),
                defaultString(draft.categoryName(), ""));
    }

    /**
     * 向组件草稿附加动态预览
     *
     * @param draft 草稿
     * @param preview 预览
     * @return 新草稿
     */
    public static AiDtos.ComponentDraft withPreview(AiDtos.ComponentDraft draft,
                                              com.company.componenthub.component.dto.CatalogDtos.ComponentPreview preview) {
        return new AiDtos.ComponentDraft(draft.name(), draft.code(), draft.componentType(), draft.summary(),
                draft.usageGuide(), draft.accessibilityGuide(), draft.compatibilityGuide(), draft.tags(), draft.props(),
                draft.events(), draft.slots(), draft.methods(), draft.cssVariables(), draft.dependencies(),
                draft.examples(), preview, draft.categoryName());
    }

    /**
     * 约束组件类型为数据库枚举
     *
     * @param componentType 组件类型
     * @return BASE 或 BUSINESS
     */
    static String normalizeComponentType(String componentType) {
        return "BUSINESS".equalsIgnoreCase(componentType) ? "BUSINESS" : "BASE";
    }

    /**
     * 空白文本使用默认值
     *
     * @param value 文本
     * @param fallback 默认值
     * @return 处理结果
     */
    static String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
