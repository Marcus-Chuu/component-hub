package com.company.componenthub.ai.extraction;

import java.io.Serializable;
import java.util.List;

/**
 * description : 从组件源码静态提取的不可变结构化事实（AST 或规则提取），作为 LLM 推理与草稿对账的事实锚点
 *
 * @param framework 识别出的前端框架（VUE2 / VUE3 / REACT）
 * @param props 静态识别的属性列表
 * @param events 静态识别的事件列表
 * @param slots 静态识别的插槽列表
 * @param methods 静态识别的暴露方法列表
 * @param cssVariables 静态识别的 CSS 变量列表
 * @param dependencies 静态识别的外部 npm 依赖包名列表
 * @param extractionSource 提取来源标识（NODE_AST / JAVA_STATIC / NONE）
 */
public record ComponentFacts(
        String framework,
        List<PropFact> props,
        List<EventFact> events,
        List<SlotFact> slots,
        List<MethodFact> methods,
        List<CssVarFact> cssVariables,
        List<String> dependencies,
        String extractionSource
) implements Serializable {
    public ComponentFacts {
        framework = framework == null ? "" : framework;
        props = props == null ? List.of() : List.copyOf(props);
        events = events == null ? List.of() : List.copyOf(events);
        slots = slots == null ? List.of() : List.copyOf(slots);
        methods = methods == null ? List.of() : List.copyOf(methods);
        cssVariables = cssVariables == null ? List.of() : List.copyOf(cssVariables);
        dependencies = dependencies == null ? List.of() : List.copyOf(dependencies);
        extractionSource = extractionSource == null ? "NONE" : extractionSource;
    }

    /**
     * description : 返回空事实集合
     *
     * @return 空组件事实
     */
    public static ComponentFacts empty() {
        return new ComponentFacts("", List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), "NONE");
    }

    /**
     * description : 判断是否未提取出任何有效接口事实
     *
     * @return 是否为空
     */
    public boolean isEmpty() {
        return props.isEmpty() && events.isEmpty() && slots.isEmpty()
                && methods.isEmpty() && cssVariables.isEmpty() && dependencies.isEmpty();
    }

    /**
     * description : 组装注入提示词的 AST 事实锚点文本；空事实时返回空串以减少无关噪声
     *
     * @return 事实锚点提示词片段
     */
    public String toFactAnchorPrompt() {
        if (isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("【静态代码事实锚点（").append(extractionSource).append(" 已核实，严禁篡改名称或遗漏）】\n");
        if (!framework.isBlank()) {
            sb.append("- 框架：").append(framework).append('\n');
        }
        if (!props.isEmpty()) {
            sb.append("- Props（共 ").append(props.size()).append(" 项）：");
            sb.append(props.stream()
                    .map(p -> p.name() + "(" + p.dataType()
                            + (p.required() ? ", required" : "")
                            + (p.defaultValue().isBlank() ? "" : ", default=" + p.defaultValue()) + ")")
                    .collect(java.util.stream.Collectors.joining("; ")));
            sb.append('\n');
        }
        if (!events.isEmpty()) {
            sb.append("- Events（共 ").append(events.size()).append(" 项）：");
            sb.append(events.stream()
                    .map(e -> e.name() + (e.callbackParams().isBlank() ? "" : "(" + e.callbackParams() + ")"))
                    .collect(java.util.stream.Collectors.joining("; ")));
            sb.append('\n');
        }
        if (!slots.isEmpty()) {
            sb.append("- Slots（共 ").append(slots.size()).append(" 项）：");
            sb.append(slots.stream()
                    .map(s -> s.name() + (s.slotProps().isBlank() ? "" : "{props: " + s.slotProps() + "}"))
                    .collect(java.util.stream.Collectors.joining("; ")));
            sb.append('\n');
        }
        if (!methods.isEmpty()) {
            sb.append("- Exposed Methods：");
            sb.append(methods.stream().map(MethodFact::name).collect(java.util.stream.Collectors.joining(", ")));
            sb.append('\n');
        }
        if (!cssVariables.isEmpty()) {
            sb.append("- CSS Variables：");
            sb.append(cssVariables.stream()
                    .map(c -> c.name() + (c.defaultValue().isBlank() ? "" : "=" + c.defaultValue()))
                    .collect(java.util.stream.Collectors.joining(", ")));
            sb.append('\n');
        }
        if (!dependencies.isEmpty()) {
            sb.append("- External Dependencies：").append(String.join(", ", dependencies)).append('\n');
        }
        sb.append("请在以上精确契约的基础上补充中文语义说明、使用场景与可编译示例；如核心信息已齐备，请直接输出最终 JSON，避免重复调用文件读取工具。");
        return sb.toString();
    }

    /**
     * description : 静态提取的 Prop 事实
     */
    public record PropFact(String name, String dataType, boolean required, String defaultValue, String optionalValues) implements Serializable {
        public PropFact {
            name = name == null ? "" : name.trim();
            dataType = dataType == null || dataType.isBlank() ? "unknown" : dataType.trim();
            defaultValue = defaultValue == null ? "" : defaultValue.trim();
            optionalValues = optionalValues == null ? "" : optionalValues.trim();
        }
    }

    /**
     * description : 静态提取的事件事实
     */
    public record EventFact(String name, String callbackParams, String returnType) implements Serializable {
        public EventFact {
            name = name == null ? "" : name.trim();
            callbackParams = callbackParams == null ? "" : callbackParams.trim();
            returnType = returnType == null || returnType.isBlank() ? "void" : returnType.trim();
        }
    }

    /**
     * description : 静态提取的插槽事实
     */
    public record SlotFact(String name, String slotProps) implements Serializable {
        public SlotFact {
            name = name == null || name.isBlank() ? "default" : name.trim();
            slotProps = slotProps == null ? "" : slotProps.trim();
        }
    }

    /**
     * description : 静态提取的暴露方法事实
     */
    public record MethodFact(String name, String methodParams, String returnType) implements Serializable {
        public MethodFact {
            name = name == null ? "" : name.trim();
            methodParams = methodParams == null ? "" : methodParams.trim();
            returnType = returnType == null || returnType.isBlank() ? "void" : returnType.trim();
        }
    }

    /**
     * description : 静态提取的 CSS 变量事实
     */
    public record CssVarFact(String name, String defaultValue) implements Serializable {
        public CssVarFact {
            name = name == null ? "" : name.trim();
            defaultValue = defaultValue == null ? "" : defaultValue.trim();
        }
    }
}
