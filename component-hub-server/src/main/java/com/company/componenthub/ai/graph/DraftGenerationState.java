package com.company.componenthub.ai.graph;

import com.company.componenthub.ai.dto.AiDtos;
import com.company.componenthub.ai.extraction.ComponentFacts;
import org.bsc.langgraph4j.state.AgentState;
import org.bsc.langgraph4j.state.Channel;
import org.bsc.langgraph4j.state.Channels;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * description : 组件文档生成 LangGraph4j 状态对象，承载源码上下文、AST 事实锚点、模型草稿、校验诊断与内网调用预算控制
 */
public class DraftGenerationState extends AgentState {
    public static final String SOURCE_NAME = "sourceName";
    public static final String COMPONENT_TYPE = "componentType";
    public static final String CONTEXT = "context";
    public static final String GUIDANCE = "guidance";
    public static final String MODEL_NAME = "modelName";
    public static final String DEADLINE_NANOS = "deadlineNanos";
    public static final String MAX_LLM_CALLS = "maxLlmCalls";
    public static final String LLM_CALLS_USED = "llmCallsUsed";
    public static final String REPAIR_ATTEMPTS = "repairAttempts";
    public static final String FACTS = "facts";
    public static final String DRAFT = "draft";
    public static final String HAS_DRAFT = "hasDraft";
    public static final String MODE = "mode";
    public static final String EXAMPLE_ISSUES = "exampleIssues";
    public static final String WARNINGS = "warnings";

    private static final AiDtos.ComponentDraft EMPTY_DRAFT = new AiDtos.ComponentDraft(
            "", "", "BASE", "", "", "", "",
            List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null, ""
    );

    public static final Map<String, Channel<?>> SCHEMA = Map.ofEntries(
            Map.entry(SOURCE_NAME, Channels.base(() -> "")),
            Map.entry(COMPONENT_TYPE, Channels.base(() -> "BASE")),
            Map.entry(CONTEXT, Channels.base(() -> "")),
            Map.entry(GUIDANCE, Channels.base(() -> "")),
            Map.entry(MODEL_NAME, Channels.base(() -> "")),
            Map.entry(DEADLINE_NANOS, Channels.base(() -> 0L)),
            Map.entry(MAX_LLM_CALLS, Channels.base(() -> 2)),
            Map.entry(LLM_CALLS_USED, Channels.base(() -> 0)),
            Map.entry(REPAIR_ATTEMPTS, Channels.base(() -> 0)),
            Map.entry(FACTS, Channels.base(ComponentFacts::empty)),
            Map.entry(DRAFT, Channels.base(() -> EMPTY_DRAFT)),
            Map.entry(HAS_DRAFT, Channels.base(() -> Boolean.FALSE)),
            Map.entry(MODE, Channels.base(() -> "MODEL")),
            Map.entry(EXAMPLE_ISSUES, Channels.<List<String>>base(() -> List.of())),
            Map.entry(WARNINGS, Channels.<String>appender(ArrayList::new))
    );

    public DraftGenerationState(Map<String, Object> initData) {
        super(initData);
    }

    public String sourceName() {
        return this.<String>value(SOURCE_NAME).orElse("");
    }

    public String componentType() {
        return this.<String>value(COMPONENT_TYPE).orElse("BASE");
    }

    public String context() {
        return this.<String>value(CONTEXT).orElse("");
    }

    public String guidance() {
        return this.<String>value(GUIDANCE).orElse("");
    }

    public String modelName() {
        return this.<String>value(MODEL_NAME).orElse("");
    }

    public long deadlineNanos() {
        return this.<Long>value(DEADLINE_NANOS).orElse(0L);
    }

    public int maxLlmCalls() {
        return this.<Integer>value(MAX_LLM_CALLS).orElse(2);
    }

    public int llmCallsUsed() {
        return this.<Integer>value(LLM_CALLS_USED).orElse(0);
    }

    public int repairAttempts() {
        return this.<Integer>value(REPAIR_ATTEMPTS).orElse(0);
    }

    public ComponentFacts facts() {
        return this.<ComponentFacts>value(FACTS).orElseGet(ComponentFacts::empty);
    }

    public AiDtos.ComponentDraft draft() {
        if (!this.<Boolean>value(HAS_DRAFT).orElse(false)) {
            return null;
        }
        return this.<AiDtos.ComponentDraft>value(DRAFT).orElse(null);
    }

    public String mode() {
        return this.<String>value(MODE).orElse("MODEL");
    }

    public List<String> exampleIssues() {
        return this.<List<String>>value(EXAMPLE_ISSUES).orElse(List.of());
    }

    public List<String> warnings() {
        return this.<List<String>>value(WARNINGS).orElse(List.of());
    }

    public long remainingNanos() {
        return deadlineNanos() - System.nanoTime();
    }

    public boolean canSpendLlmCall() {
        return llmCallsUsed() < maxLlmCalls();
    }
}
