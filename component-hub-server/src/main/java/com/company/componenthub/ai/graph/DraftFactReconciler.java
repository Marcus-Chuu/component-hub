package com.company.componenthub.ai.graph;

import com.company.componenthub.ai.dto.AiDtos;
import com.company.componenthub.ai.extraction.ComponentFacts;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * description : 确定性 AST 事实对账器；在不覆盖 LLM 中文语义说明的前提下，补齐遗漏的 Props/Events/Slots/Methods/CSS/依赖，并回填缺失类型或默认值
 */
@Component
public class DraftFactReconciler {
    private static final String DEFAULT_VERSION = "1.0.0";

    /**
     * description : 将静态提取事实对账并合并至草稿对象
     *
     * @param draft 原始草稿
     * @param facts 静态提取事实
     * @return 对账结果（包含新草稿与统计计数）
     */
    public Result reconcile(AiDtos.ComponentDraft draft, ComponentFacts facts) {
        if (draft == null || facts == null || facts.isEmpty()) {
            return new Result(draft, 0, 0);
        }
        Counters counters = new Counters();

        List<AiDtos.EventDraft> events = reconcileEvents(draft.events(), facts.events(), counters);
        List<AiDtos.PropDraft> props = reconcileProps(draft.props(), events, facts.props(), facts.framework(), counters);
        List<AiDtos.SlotDraft> slots = reconcileSlots(draft.slots(), facts.slots(), counters);
        List<AiDtos.MethodDraft> methods = reconcileMethods(draft.methods(), facts.methods(), counters);
        List<AiDtos.CssVariableDraft> cssVariables = reconcileCssVars(draft.cssVariables(), facts.cssVariables(), counters);
        List<AiDtos.DependencyDraft> dependencies = reconcileDependencies(draft.dependencies(), facts.dependencies(), counters);

        AiDtos.ComponentDraft merged = new AiDtos.ComponentDraft(
                draft.name(),
                draft.code(),
                draft.componentType(),
                draft.summary(),
                draft.usageGuide(),
                draft.accessibilityGuide(),
                draft.compatibilityGuide(),
                draft.tags(),
                props,
                events,
                slots,
                methods,
                cssVariables,
                dependencies,
                draft.examples(),
                draft.preview(),
                draft.categoryName()
        );
        return new Result(merged, counters.added, counters.backfilled);
    }

    private List<AiDtos.PropDraft> reconcileProps(
            List<AiDtos.PropDraft> existing,
            List<AiDtos.EventDraft> reconciledEvents,
            List<ComponentFacts.PropFact> facts,
            String framework,
            Counters counters
    ) {
        List<AiDtos.PropDraft> result = new ArrayList<>();
        MapBackedIndex factIndex = new MapBackedIndex();
        for (ComponentFacts.PropFact fact : facts) {
            factIndex.props.put(normalizeKey(fact.name()), fact);
        }

        Set<String> seen = new LinkedHashSet<>();
        for (AiDtos.PropDraft prop : existing) {
            String key = normalizeKey(prop.name());
            seen.add(key);
            ComponentFacts.PropFact match = factIndex.props.get(key);
            if (match != null) {
                result.add(backfillProp(prop, match, counters));
            } else {
                result.add(prop);
            }
        }

        Set<String> eventKeys = new LinkedHashSet<>();
        for (AiDtos.EventDraft event : reconciledEvents) {
            eventKeys.add(normalizeKey(event.name()));
        }

        boolean isReact = "REACT".equalsIgnoreCase(framework);
        int nextSort = nextSortNo(existing.stream().map(AiDtos.PropDraft::sortNo).toList());
        for (ComponentFacts.PropFact fact : facts) {
            String key = normalizeKey(fact.name());
            if (fact.name().isBlank() || seen.contains(key)) {
                continue;
            }
            // React callback props (e.g. onClose) may already be documented by the LLM under events
            if (isReact && isReactCallbackName(fact.name()) && eventKeys.contains(key)) {
                continue;
            }
            seen.add(key);
            counters.added++;
            result.add(new AiDtos.PropDraft(
                    fact.name(),
                    "",
                    fact.dataType(),
                    fact.defaultValue(),
                    fact.required(),
                    fact.optionalValues(),
                    DEFAULT_VERSION,
                    nextSort++
            ));
        }
        return List.copyOf(result);
    }

    private AiDtos.PropDraft backfillProp(AiDtos.PropDraft prop, ComponentFacts.PropFact fact, Counters counters) {
        String dataType = prop.dataType();
        String defaultValue = prop.defaultValue();
        String optionalValues = prop.optionalValues();
        boolean required = prop.required() || fact.required();
        boolean changed = required != prop.required();

        if ((isMissingType(dataType)) && !isMissingType(fact.dataType())) {
            dataType = fact.dataType();
            changed = true;
        }
        if ((defaultValue == null || defaultValue.isBlank()) && !fact.defaultValue().isBlank()) {
            defaultValue = fact.defaultValue();
            changed = true;
        }
        if ((optionalValues == null || optionalValues.isBlank()) && !fact.optionalValues().isBlank()) {
            optionalValues = fact.optionalValues();
            changed = true;
        }
        if (!changed) {
            return prop;
        }
        counters.backfilled++;
        return new AiDtos.PropDraft(
                prop.name(),
                prop.description(),
                dataType,
                defaultValue,
                required,
                optionalValues,
                prop.versionNo(),
                prop.sortNo()
        );
    }

    private List<AiDtos.EventDraft> reconcileEvents(
            List<AiDtos.EventDraft> existing,
            List<ComponentFacts.EventFact> facts,
            Counters counters
    ) {
        List<AiDtos.EventDraft> result = new ArrayList<>(existing);
        Set<String> seen = new LinkedHashSet<>();
        for (AiDtos.EventDraft event : existing) {
            seen.add(normalizeKey(event.name()));
        }
        int nextSort = nextSortNo(existing.stream().map(AiDtos.EventDraft::sortNo).toList());
        for (ComponentFacts.EventFact fact : facts) {
            String key = normalizeKey(fact.name());
            if (fact.name().isBlank() || seen.contains(key)) {
                continue;
            }
            seen.add(key);
            counters.added++;
            result.add(new AiDtos.EventDraft(
                    fact.name(),
                    "",
                    fact.callbackParams(),
                    "",
                    fact.returnType(),
                    DEFAULT_VERSION,
                    nextSort++
            ));
        }
        return List.copyOf(result);
    }

    private List<AiDtos.SlotDraft> reconcileSlots(
            List<AiDtos.SlotDraft> existing,
            List<ComponentFacts.SlotFact> facts,
            Counters counters
    ) {
        List<AiDtos.SlotDraft> result = new ArrayList<>(existing);
        Set<String> seen = new LinkedHashSet<>();
        for (AiDtos.SlotDraft slot : existing) {
            seen.add(normalizeKey(slot.name()));
        }
        int nextSort = nextSortNo(existing.stream().map(AiDtos.SlotDraft::sortNo).toList());
        for (ComponentFacts.SlotFact fact : facts) {
            String key = normalizeKey(fact.name());
            if (seen.contains(key)) {
                continue;
            }
            seen.add(key);
            counters.added++;
            result.add(new AiDtos.SlotDraft(
                    fact.name(),
                    "",
                    fact.slotProps(),
                    "",
                    DEFAULT_VERSION,
                    nextSort++
            ));
        }
        return List.copyOf(result);
    }

    private List<AiDtos.MethodDraft> reconcileMethods(
            List<AiDtos.MethodDraft> existing,
            List<ComponentFacts.MethodFact> facts,
            Counters counters
    ) {
        List<AiDtos.MethodDraft> result = new ArrayList<>(existing);
        Set<String> seen = new LinkedHashSet<>();
        for (AiDtos.MethodDraft method : existing) {
            seen.add(normalizeKey(method.name()));
        }
        int nextSort = nextSortNo(existing.stream().map(AiDtos.MethodDraft::sortNo).toList());
        for (ComponentFacts.MethodFact fact : facts) {
            String key = normalizeKey(fact.name());
            if (fact.name().isBlank() || seen.contains(key)) {
                continue;
            }
            seen.add(key);
            counters.added++;
            result.add(new AiDtos.MethodDraft(
                    fact.name(),
                    "",
                    fact.methodParams(),
                    fact.returnType(),
                    false,
                    DEFAULT_VERSION,
                    nextSort++
            ));
        }
        return List.copyOf(result);
    }

    private List<AiDtos.CssVariableDraft> reconcileCssVars(
            List<AiDtos.CssVariableDraft> existing,
            List<ComponentFacts.CssVarFact> facts,
            Counters counters
    ) {
        List<AiDtos.CssVariableDraft> result = new ArrayList<>(existing);
        Set<String> seen = new LinkedHashSet<>();
        for (AiDtos.CssVariableDraft item : existing) {
            if (item.name() != null) {
                seen.add(item.name().trim().toLowerCase(Locale.ROOT));
            }
        }
        int nextSort = nextSortNo(existing.stream().map(AiDtos.CssVariableDraft::sortNo).toList());
        for (ComponentFacts.CssVarFact fact : facts) {
            String key = fact.name().toLowerCase(Locale.ROOT);
            if (fact.name().isBlank() || seen.contains(key)) {
                continue;
            }
            seen.add(key);
            counters.added++;
            result.add(new AiDtos.CssVariableDraft(
                    fact.name(),
                    "",
                    fact.defaultValue(),
                    ":root",
                    DEFAULT_VERSION,
                    nextSort++
            ));
        }
        return List.copyOf(result);
    }

    private List<AiDtos.DependencyDraft> reconcileDependencies(
            List<AiDtos.DependencyDraft> existing,
            List<String> facts,
            Counters counters
    ) {
        List<AiDtos.DependencyDraft> result = new ArrayList<>(existing);
        Set<String> seen = new LinkedHashSet<>();
        for (AiDtos.DependencyDraft dep : existing) {
            if (dep.packageName() != null) {
                seen.add(dep.packageName().trim().toLowerCase(Locale.ROOT));
            }
        }
        int nextSort = nextSortNo(existing.stream().map(AiDtos.DependencyDraft::sortNo).toList());
        for (String pkg : facts) {
            if (pkg == null || pkg.isBlank()) {
                continue;
            }
            String normalized = pkg.trim().toLowerCase(Locale.ROOT);
            if (seen.contains(normalized)) {
                continue;
            }
            seen.add(normalized);
            counters.added++;
            result.add(new AiDtos.DependencyDraft(
                    pkg.trim(),
                    "",
                    isCoreFrameworkPackage(normalized) ? "PEER" : "RUNTIME",
                    !isCoreFrameworkPackage(normalized),
                    "静态导入扫描识别的外部依赖",
                    nextSort++
            ));
        }
        return List.copyOf(result);
    }

    private static boolean isCoreFrameworkPackage(String pkg) {
        return "vue".equals(pkg) || "react".equals(pkg) || "react-dom".equals(pkg);
    }

    private static boolean isReactCallbackName(String name) {
        return name.length() > 2 && name.startsWith("on") && Character.isUpperCase(name.charAt(2));
    }

    private static boolean isMissingType(String dataType) {
        if (dataType == null || dataType.isBlank()) {
            return true;
        }
        String lower = dataType.trim().toLowerCase(Locale.ROOT);
        return "unknown".equals(lower) || "any".equals(lower);
    }

    private static String normalizeKey(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("-", "").replace("_", "").trim().toLowerCase(Locale.ROOT);
    }

    private static int nextSortNo(List<Integer> existingSorts) {
        int max = 0;
        for (Integer sortNo : existingSorts) {
            if (sortNo != null && sortNo > max) {
                max = sortNo;
            }
        }
        return max + 1;
    }

    private static final class MapBackedIndex {
        final java.util.Map<String, ComponentFacts.PropFact> props = new java.util.LinkedHashMap<>();
    }

    private static final class Counters {
        int added = 0;
        int backfilled = 0;
    }

    public record Result(AiDtos.ComponentDraft draft, int addedCount, int backfilledCount) {
    }
}
