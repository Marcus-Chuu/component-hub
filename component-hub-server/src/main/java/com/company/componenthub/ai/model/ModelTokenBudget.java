package com.company.componenthub.ai.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** A conservative UTF-8 byte bound for byte-BPE models, NOT an exact tokenizer count. */
final class ModelTokenBudget {
    static final String CONTEXT_MARKER = "\n\n组件上下文：\n";
    private static final String TRUNCATED = "\n[上下文已按模型预算截断]";
    private static final ObjectMapper JSON = new ObjectMapper();
    private final int inputLimit;
    final int outputLimit;
    ModelTokenBudget(AiModelProperties.ModelOption model) {
        if (model.getContextWindowTokens() < 1024 || model.getContextWindowTokens() > 2_000_000
                || model.getMaxInputTokens() < 512 || model.getMaxInputTokens() > model.getContextWindowTokens()
                || model.getMaxOutputTokens() < 128 || model.getMaxOutputTokens() >= model.getContextWindowTokens()
                || model.getSafetyTokens() < 256 || model.getSafetyTokens() >= model.getContextWindowTokens())
            throw new IllegalArgumentException("Invalid model context/output token budget");
        inputLimit = Math.min(model.getMaxInputTokens(), model.getContextWindowTokens() - model.getMaxOutputTokens() - model.getSafetyTokens());
        outputLimit = model.getMaxOutputTokens();
        if (inputLimit < 512 || outputLimit < 128 || model.getSafetyTokens() < 256 || model.getContextWindowTokens() > 2_000_000)
            throw new IllegalArgumentException("Invalid model context/output token budget");
    }
    String context(String context, ModelInvocation invocation) {
        if (context == null) return "";
        int sourceLimit = Math.max(128, inputLimit / 2);
        if (bytes(context) <= sourceLimit) return context;
        invocation.truncated = true;
        // Demo contexts are JSON: trim source values rather than cutting JSON escape sequences.
        try {
            JsonNode parsed = JSON.readTree(context);
            if (parsed instanceof ObjectNode object && object.path("sources") instanceof ObjectNode sources) {
                var names = new java.util.ArrayList<String>(); sources.fieldNames().forEachRemaining(names::add);
                java.util.Collections.reverse(names);
                for (String name : names) {
                    if (bytes(object.toString()) <= sourceLimit) return object.toString();
                    sources.put(name, prefix(sources.path(name).asText(), Math.max(64, sourceLimit / Math.max(2, names.size()))));
                }
                if (bytes(object.toString()) <= sourceLimit) return object.toString();
            }
        } catch (IOException ignored) { /* Repository context uses ordered --- file --- sections. */ }
        return prefix(context, sourceLimit);
    }
    byte[] fit(byte[] body, ModelInvocation invocation) {
        try {
            ObjectNode request = (ObjectNode) JSON.readTree(body);
            request.put("max_tokens", outputLimit);
            request.remove("max_completion_tokens");
            if (bound(request) > inputLimit) {
                // Keep every tool-call ID and response pair; reduce old read-only tool results first.
                for (JsonNode message : request.path("messages")) {
                    if (bound(request) <= inputLimit) break;
                    if (message.path("role").asText().equals("tool") && message.path("content").isTextual())
                        shrink(request, (ObjectNode) message, "", invocation);
                }
                for (JsonNode message : request.path("messages")) {
                    if (bound(request) <= inputLimit) break;
                    if (!message.path("role").asText().equals("user") || !message.path("content").isTextual()) continue;
                    String content = message.path("content").asText();
                    int start = content.indexOf(CONTEXT_MARKER);
                    if (start >= 0) shrink(request, (ObjectNode) message, content.substring(0, start + CONTEXT_MARKER.length()), invocation);
                }
            }
            int estimate = bound(request);
            if (estimate > inputLimit) throw new ModelCallException(ModelCallException.Kind.CONTEXT_LIMIT,
                    "系统提示词、工具定义或对话历史超过模型输入预算，请缩小组件上下文");
            invocation.inputBound = Math.max(invocation.inputBound, estimate);
            return JSON.writeValueAsBytes(request);
        } catch (IOException | ClassCastException failure) {
            throw new ModelCallException(ModelCallException.Kind.BAD_REQUEST, "模型请求数据无法按预算校验");
        }
    }
    private void shrink(ObjectNode request, ObjectNode message, String keep, ModelInvocation invocation) {
        String content = message.path("content").asText();
        String removable = content.substring(Math.min(keep.length(), content.length()));
        int lo = 0, hi = removable.codePointCount(0, removable.length());
        message.put("content", keep + TRUNCATED);
        if (bound(request) <= inputLimit) {
            while (lo < hi) {
                int mid = (lo + hi + 1) / 2;
                message.put("content", keep + removable.substring(0, removable.offsetByCodePoints(0, mid)) + TRUNCATED);
                if (bound(request) <= inputLimit) lo = mid; else hi = mid - 1;
            }
        }
        message.put("content", keep + removable.substring(0, removable.offsetByCodePoints(0, lo)) + TRUNCATED);
        invocation.truncated = true;
    }
    private static int bound(JsonNode request) { return bytes(request.toString()) + 256; }
    static int bytes(String text) { return text.getBytes(StandardCharsets.UTF_8).length; }
    static String prefix(String text, int maxBytes) {
        if (bytes(text) <= maxBytes) return text;
        int lo = 0, hi = text.codePointCount(0, text.length());
        while (lo < hi) {
            int mid = (lo + hi + 1) / 2;
            if (bytes(text.substring(0, text.offsetByCodePoints(0, mid))) + bytes(TRUNCATED) <= maxBytes) lo = mid; else hi = mid - 1;
        }
        return text.substring(0, text.offsetByCodePoints(0, lo)) + TRUNCATED;
    }
}
