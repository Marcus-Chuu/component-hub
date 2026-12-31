package com.company.componenthub.ai.extraction;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * description : 纯 Java 静态事实提取器，用于无 Node/AST 编译器环境时的确定性降级提取（支持 Vue2/3 与 React）
 */
@Component
public class JavaStaticFactExtractor implements ComponentFactExtractor {
    private static final Pattern DEFINE_PROPS_GENERIC = Pattern.compile(
            "defineProps\\s*<\\s*([^>]+?)\\s*>\\s*\\(", Pattern.DOTALL);
    private static final Pattern DEFINE_PROPS_RUNTIME = Pattern.compile(
            "defineProps\\s*\\(\\s*(\\{[\\s\\S]*?\\}|\\[[\\s\\S]*?\\])\\s*\\)");
    private static final Pattern OPTIONS_PROPS = Pattern.compile(
            "props\\s*:\\s*(\\{[\\s\\S]*?\\n\\s*\\}|\\[[^\\]]*\\])");
    private static final Pattern WITH_DEFAULTS_BODY = Pattern.compile(
            "withDefaults\\s*\\([\\s\\S]*?,\\s*\\{([\\s\\S]*?)\\}\\s*\\)");
    private static final Pattern DEFINE_MODEL = Pattern.compile(
            "defineModel(?:\\s*<\\s*([^>]+?)\\s*>)?\\s*\\(([^)]*)\\)");
    private static final Pattern DEFINE_EMITS_TYPE = Pattern.compile(
            "defineEmits\\s*<\\s*\\{([\\s\\S]*?)\\}\\s*>\\s*\\(");
    private static final Pattern DEFINE_EMITS_CALL_SIG = Pattern.compile(
            "\\(\\s*(?:e|event)\\s*:\\s*['\"]([^'\"]+)['\"](?:\\s*,\\s*([^)]*))?\\)\\s*(?::|=>)\\s*(\\w+)?");
    private static final Pattern DEFINE_EMITS_ARRAY = Pattern.compile(
            "defineEmits\\s*\\(\\s*\\[([^\\]]*)\\]");
    private static final Pattern OPTIONS_EMITS_ARRAY = Pattern.compile(
            "emits\\s*:\\s*\\[([^\\]]*)\\]");
    private static final Pattern CALL_EMIT = Pattern.compile(
            "(?:\\$emit|emit)\\(\\s*['\"]([a-zA-Z0-9:_-]+)['\"]");
    private static final Pattern DEFINE_EXPOSE = Pattern.compile(
            "defineExpose\\s*\\(\\s*\\{([\\s\\S]*?)\\}\\s*\\)");
    private static final Pattern OPTIONS_EXPOSE = Pattern.compile(
            "expose\\s*:\\s*\\[([^\\]]*)\\]");
    private static final Pattern SLOT_TAG = Pattern.compile("<slot\\b([^>]*)/?>", Pattern.CASE_INSENSITIVE);
    private static final Pattern SLOT_NAME_ATTR = Pattern.compile("\\bname\\s*=\\s*['\"]([^'\"]+)['\"]");
    private static final Pattern SLOT_BOUND_ATTR = Pattern.compile(":([a-zA-Z0-9_-]+)\\s*=");
    private static final Pattern CSS_VAR_DECL = Pattern.compile("(--[a-zA-Z0-9_-]+)\\s*:\\s*([^;{}\n]+)");
    private static final Pattern CSS_VAR_REF = Pattern.compile("var\\(\\s*(--[a-zA-Z0-9_-]+)(?:\\s*,\\s*([^)]+))?\\)");
    private static final Pattern IMPORT_STMT = Pattern.compile(
            "(?m)^\\s*import\\s+(?:[\\s\\S]*?\\s+from\\s+)?['\"]([^'\"]+)['\"]");
    private static final Pattern TS_PROP_LINE = Pattern.compile(
            "([a-zA-Z_$][\\w$]*)\\s*(\\??)\\s*:\\s*([^;\\n]+)");
    private static final Pattern RUNTIME_PROP_ENTRY = Pattern.compile(
            "([a-zA-Z_$][\\w$]*)\\s*:\\s*(\\{[^}]*\\}|\\[[^\\]]*\\]|[A-Z][\\w$]*)(?:,|\\s*$)", Pattern.MULTILINE);
    private static final Pattern INTERFACE_OR_TYPE = Pattern.compile(
            "(?:export\\s+)?(?:interface|type)\\s+([A-Z][\\w$]*)\\s*(?:=|\\{)");
    private static final Pattern USE_IMPERATIVE_HANDLE = Pattern.compile(
            "useImperativeHandle\\s*\\([^,]+,\\s*\\(\\)\\s*=>\\s*\\(\\s*\\{([\\s\\S]*?)\\}\\s*\\)");

    @Override
    public ComponentFacts extract(String sourceName, String context) {
        if (context == null || context.isBlank()) {
            return ComponentFacts.empty();
        }
        SourceContextSplitter.SplitResult split = SourceContextSplitter.split(sourceName, context);
        String entry = split.entrySource();
        boolean isReact = isReactSource(sourceName, entry);

        if (!looksLikeComponentCode(entry)) {
            return ComponentFacts.empty();
        }

        String framework = detectFramework(isReact, entry);
        Map<String, ComponentFacts.PropFact> props = new LinkedHashMap<>();
        Map<String, ComponentFacts.EventFact> events = new LinkedHashMap<>();
        Map<String, ComponentFacts.SlotFact> slots = new LinkedHashMap<>();
        Set<String> methods = new LinkedHashSet<>();
        Map<String, ComponentFacts.CssVarFact> cssVars = new LinkedHashMap<>();
        Set<String> deps = new LinkedHashSet<>();

        String combinedTypes = buildTypeCorpus(entry, split.auxiliarySources());
        extractImports(entry, deps);
        extractCssVars(entry, cssVars);

        if (isReact) {
            extractReactFacts(entry, combinedTypes, props, slots, methods);
        } else {
            extractVueFacts(entry, combinedTypes, props, events, slots, methods);
        }

        List<ComponentFacts.MethodFact> methodFacts = methods.stream()
                .map(name -> new ComponentFacts.MethodFact(name, "", "void"))
                .toList();
        return new ComponentFacts(
                framework,
                List.copyOf(props.values()),
                List.copyOf(events.values()),
                List.copyOf(slots.values()),
                methodFacts,
                List.copyOf(cssVars.values()),
                List.copyOf(deps),
                "JAVA_STATIC"
        );
    }

    private void extractVueFacts(
            String entry,
            String combinedTypes,
            Map<String, ComponentFacts.PropFact> props,
            Map<String, ComponentFacts.EventFact> events,
            Map<String, ComponentFacts.SlotFact> slots,
            Set<String> methods
    ) {
        Map<String, String> defaults = extractWithDefaults(entry);
        Matcher genericProps = DEFINE_PROPS_GENERIC.matcher(entry);
        if (genericProps.find()) {
            String typeSpec = genericProps.group(1).trim();
            if (typeSpec.startsWith("{") && typeSpec.endsWith("}")) {
                parseTsObjectBody(typeSpec.substring(1, typeSpec.length() - 1), defaults, props);
            } else {
                String body = findTypeBody(combinedTypes, typeSpec);
                if (!body.isBlank()) {
                    parseTsObjectBody(body, defaults, props);
                }
            }
        }
        Matcher runtimeProps = DEFINE_PROPS_RUNTIME.matcher(entry);
        if (runtimeProps.find()) {
            parseRuntimeProps(runtimeProps.group(1), props);
        } else {
            Matcher optProps = OPTIONS_PROPS.matcher(entry);
            if (optProps.find()) {
                parseRuntimeProps(optProps.group(1), props);
            }
        }

        Matcher modelMatcher = DEFINE_MODEL.matcher(entry);
        while (modelMatcher.find()) {
            String type = modelMatcher.group(1) == null ? "any" : modelMatcher.group(1).trim();
            String args = modelMatcher.group(2) == null ? "" : modelMatcher.group(2).trim();
            String modelName = "modelValue";
            Matcher nameMatch = Pattern.compile("^['\"]([^'\"]+)['\"]").matcher(args);
            if (nameMatch.find()) {
                modelName = nameMatch.group(1);
            }
            props.putIfAbsent(modelName, new ComponentFacts.PropFact(modelName, type, false, "", ""));
            String evtName = "update:" + modelName;
            events.putIfAbsent(evtName, new ComponentFacts.EventFact(evtName, modelName + ": " + type, "void"));
        }

        Matcher emitType = DEFINE_EMITS_TYPE.matcher(entry);
        if (emitType.find()) {
            String body = emitType.group(1);
            Matcher callSig = DEFINE_EMITS_CALL_SIG.matcher(body);
            boolean matchedCallSig = false;
            while (callSig.find()) {
                matchedCallSig = true;
                String name = callSig.group(1);
                String params = callSig.group(2) == null ? "" : callSig.group(2).trim();
                String ret = callSig.group(3) == null ? "void" : callSig.group(3).trim();
                events.putIfAbsent(name, new ComponentFacts.EventFact(name, params, ret));
            }
            if (!matchedCallSig) {
                parseTsObjectEvents(body, events);
            }
        }
        extractQuotedNames(DEFINE_EMITS_ARRAY, entry, name ->
                events.putIfAbsent(name, new ComponentFacts.EventFact(name, "", "void")));
        extractQuotedNames(OPTIONS_EMITS_ARRAY, entry, name ->
                events.putIfAbsent(name, new ComponentFacts.EventFact(name, "", "void")));
        Matcher callEmit = CALL_EMIT.matcher(entry);
        while (callEmit.find()) {
            String name = callEmit.group(1);
            events.putIfAbsent(name, new ComponentFacts.EventFact(name, "", "void"));
        }

        Matcher slotMatcher = SLOT_TAG.matcher(entry);
        while (slotMatcher.find()) {
            String attrs = slotMatcher.group(1);
            Matcher nameAttr = SLOT_NAME_ATTR.matcher(attrs);
            String slotName = nameAttr.find() ? nameAttr.group(1) : "default";
            List<String> boundProps = new ArrayList<>();
            Matcher boundAttr = SLOT_BOUND_ATTR.matcher(attrs);
            while (boundAttr.find()) {
                String propName = boundAttr.group(1);
                if (!"name".equals(propName)) {
                    boundProps.add(propName);
                }
            }
            slots.putIfAbsent(slotName, new ComponentFacts.SlotFact(slotName, String.join(", ", boundProps)));
        }

        Matcher exposeMatcher = DEFINE_EXPOSE.matcher(entry);
        if (exposeMatcher.find()) {
            Matcher keyMatcher = Pattern.compile("([a-zA-Z_$][\\w$]*)\\s*(?:[,:}(]|$)").matcher(exposeMatcher.group(1));
            while (keyMatcher.find()) {
                methods.add(keyMatcher.group(1));
            }
        }
        extractQuotedNames(OPTIONS_EXPOSE, entry, methods::add);
    }

    private void extractReactFacts(
            String entry,
            String combinedTypes,
            Map<String, ComponentFacts.PropFact> props,
            Map<String, ComponentFacts.SlotFact> slots,
            Set<String> methods
    ) {
        Matcher typeNameMatcher = INTERFACE_OR_TYPE.matcher(combinedTypes);
        while (typeNameMatcher.find()) {
            String typeName = typeNameMatcher.group(1);
            if (!typeName.endsWith("Props")) {
                continue;
            }
            String body = findTypeBody(combinedTypes, typeName);
            if (!body.isBlank()) {
                parseTsObjectBody(body, Map.of(), props);
            }
        }
        if (props.containsKey("children")) {
            slots.putIfAbsent("default", new ComponentFacts.SlotFact("default", "children: ReactNode"));
        }
        Matcher handleMatcher = USE_IMPERATIVE_HANDLE.matcher(entry);
        if (handleMatcher.find()) {
            Matcher keyMatcher = Pattern.compile("([a-zA-Z_$][\\w$]*)\\s*(?:[,:}(]|$)").matcher(handleMatcher.group(1));
            while (keyMatcher.find()) {
                methods.add(keyMatcher.group(1));
            }
        }
    }

    private void extractImports(String entry, Set<String> deps) {
        Matcher matcher = IMPORT_STMT.matcher(entry);
        while (matcher.find()) {
            String spec = matcher.group(1).trim();
            if (spec.isEmpty() || spec.startsWith(".") || spec.startsWith("/") || spec.startsWith("@/")
                    || spec.startsWith("~/") || spec.startsWith("#")) {
                continue;
            }
            if (spec.startsWith("@")) {
                String[] parts = spec.split("/");
                deps.add(parts.length >= 2 ? parts[0] + "/" + parts[1] : spec);
            } else {
                deps.add(spec.split("/")[0]);
            }
        }
    }

    private void extractCssVars(String entry, Map<String, ComponentFacts.CssVarFact> cssVars) {
        Matcher decl = CSS_VAR_DECL.matcher(entry);
        while (decl.find()) {
            String name = decl.group(1).trim();
            String val = decl.group(2).trim();
            cssVars.putIfAbsent(name, new ComponentFacts.CssVarFact(name, val.startsWith("var(") ? "" : val));
        }
        Matcher ref = CSS_VAR_REF.matcher(entry);
        while (ref.find()) {
            String name = ref.group(1).trim();
            String fallback = ref.group(2) == null ? "" : ref.group(2).trim();
            cssVars.putIfAbsent(name, new ComponentFacts.CssVarFact(name, fallback));
        }
    }

    private static Map<String, String> extractWithDefaults(String entry) {
        Map<String, String> defaults = new LinkedHashMap<>();
        Matcher wd = WITH_DEFAULTS_BODY.matcher(entry);
        if (wd.find()) {
            String body = wd.group(1);
            Matcher line = Pattern.compile("([a-zA-Z_$][\\w$]*)\\s*:\\s*([^,\\n]+)").matcher(body);
            while (line.find()) {
                defaults.put(line.group(1).trim(), line.group(2).trim());
            }
        }
        return defaults;
    }

    private static void parseTsObjectBody(
            String body,
            Map<String, String> defaults,
            Map<String, ComponentFacts.PropFact> props
    ) {
        Matcher line = TS_PROP_LINE.matcher(body);
        while (line.find()) {
            String name = line.group(1).trim();
            boolean optional = "?".equals(line.group(2)) || defaults.containsKey(name);
            String type = line.group(3).trim().replaceAll(",\\s*$", "");
            String defVal = defaults.getOrDefault(name, "");
            String options = extractUnionLiterals(type);
            props.putIfAbsent(name, new ComponentFacts.PropFact(name, type, !optional, defVal, options));
        }
    }

    private static void parseTsObjectEvents(String body, Map<String, ComponentFacts.EventFact> events) {
        Matcher line = TS_PROP_LINE.matcher(body);
        while (line.find()) {
            String name = line.group(1).trim();
            String params = line.group(3).trim().replaceAll("[\\[\\],]", "").trim();
            events.putIfAbsent(name, new ComponentFacts.EventFact(name, params, "void"));
        }
    }

    private static void parseRuntimeProps(String raw, Map<String, ComponentFacts.PropFact> props) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.startsWith("[")) {
            Matcher m = Pattern.compile("['\"]([^'\"]+)['\"]").matcher(trimmed);
            while (m.find()) {
                String name = m.group(1);
                props.putIfAbsent(name, new ComponentFacts.PropFact(name, "any", false, "", ""));
            }
            return;
        }
        String inner = trimmed.startsWith("{") && trimmed.endsWith("}")
                ? trimmed.substring(1, trimmed.length() - 1)
                : trimmed;
        Matcher entry = RUNTIME_PROP_ENTRY.matcher(inner);
        while (entry.find()) {
            String name = entry.group(1).trim();
            String spec = entry.group(2).trim();
            if ("type".equals(name) || "required".equals(name) || "default".equals(name)) {
                continue;
            }
            String type = "any";
            boolean required = false;
            String defVal = "";
            if (spec.startsWith("{")) {
                Matcher t = Pattern.compile("\\btype\\s*:\\s*([^,\\n}]+)").matcher(spec);
                if (t.find()) type = t.group(1).trim();
                Matcher r = Pattern.compile("\\brequired\\s*:\\s*true\\b").matcher(spec);
                required = r.find();
                Matcher d = Pattern.compile("\\bdefault\\s*:\\s*([^,\\n}]+)").matcher(spec);
                if (d.find()) defVal = d.group(1).trim();
            } else {
                type = spec;
            }
            props.putIfAbsent(name, new ComponentFacts.PropFact(name, type, required, defVal, ""));
        }
    }

    private static String findTypeBody(String corpus, String typeName) {
        if (typeName == null || typeName.isBlank()) {
            return "";
        }
        Matcher m = Pattern.compile("(?:interface|type)\\s+" + Pattern.quote(typeName) + "\\s*(?:extends[^{]*)?(?:=\\s*)?\\{").matcher(corpus);
        if (!m.find()) {
            return "";
        }
        int start = m.end();
        int depth = 1;
        for (int i = start; i < corpus.length(); i++) {
            char c = corpus.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return corpus.substring(start, i);
                }
            }
        }
        return "";
    }

    private static String extractUnionLiterals(String type) {
        if (type == null || !type.contains("|") || !type.contains("'") && !type.contains("\"")) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        Matcher m = Pattern.compile("['\"]([^'\"]+)['\"]").matcher(type);
        while (m.find()) {
            parts.add(m.group(1));
        }
        return String.join(" / ", parts);
    }

    private static void extractQuotedNames(Pattern containerPattern, String source, java.util.function.Consumer<String> consumer) {
        Matcher container = containerPattern.matcher(source);
        while (container.find()) {
            Matcher item = Pattern.compile("['\"]([^'\"]+)['\"]").matcher(container.group(1));
            while (item.find()) {
                consumer.accept(item.group(1));
            }
        }
    }

    private static String buildTypeCorpus(String entry, List<SourceContextSplitter.AuxiliarySource> aux) {
        StringBuilder sb = new StringBuilder(entry);
        for (var file : aux) {
            if (file.content() != null && !file.content().isBlank()) {
                sb.append('\n').append(file.content());
            }
        }
        return sb.toString();
    }

    private static boolean isReactSource(String sourceName, String entry) {
        if (sourceName != null) {
            String lower = sourceName.toLowerCase(Locale.ROOT);
            if (lower.endsWith(".tsx") || lower.endsWith(".jsx")) {
                return true;
            }
        }
        return !entry.contains("<template") && (entry.contains("from 'react'") || entry.contains("from \"react\""));
    }

    private static String detectFramework(boolean isReact, String entry) {
        if (isReact) {
            return "REACT";
        }
        if ((entry.contains("Vue.extend") || entry.contains("$listeners") || entry.contains("beforeDestroy"))
                && !entry.contains("<script setup")) {
            return "VUE2";
        }
        return "VUE3";
    }

    private static boolean looksLikeComponentCode(String entry) {
        return entry.contains("<template")
                || entry.contains("<script")
                || entry.contains("defineProps")
                || entry.contains("defineComponent")
                || entry.contains("export ")
                || entry.contains("import ")
                || entry.contains("interface ")
                || entry.contains("Props");
    }
}
