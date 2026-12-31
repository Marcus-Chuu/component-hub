package com.company.componenthub.ai.graph;

import com.company.componenthub.ai.application.AiDraftCodec;
import com.company.componenthub.ai.application.RuleDraftParser;
import com.company.componenthub.ai.dto.AiDtos;
import com.company.componenthub.ai.extraction.ComponentFactExtractor;
import com.company.componenthub.ai.extraction.ComponentFacts;
import com.company.componenthub.ai.model.ModelCallException;
import com.company.componenthub.ai.model.ModelCalls;
import com.company.componenthub.ai.model.ModelGateway;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphDefinition;
import org.bsc.langgraph4j.GraphInput;
import org.bsc.langgraph4j.GraphStateException;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.StateGraph;
import org.bsc.langgraph4j.action.AsyncEdgeAction;
import org.bsc.langgraph4j.action.AsyncNodeAction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/**
 * description : 基于 LangGraph4j 的组件文档生成工作流图（面向低并发慢速内网模型设计，严格限制每组件最多 1~2 次 LLM 调用）
 */
@Component
public class ComponentDraftGraph {
    private static final Logger log = LoggerFactory.getLogger(ComponentDraftGraph.class);
    static final int DEFAULT_MAX_LLM_CALLS = 2;
    static final long MIN_REPAIR_REMAINING_NANOS = Duration.ofSeconds(15).toNanos();

    private static final String NODE_EXTRACT_FACTS = "extract_facts";
    private static final String NODE_GENERATE_DRAFT = "generate_draft";
    private static final String NODE_VERIFY_EXAMPLES = "verify_examples";
    private static final String NODE_REPAIR_EXAMPLES = "repair_examples";
    private static final String NODE_RECONCILE_FACTS = "reconcile_facts";

    private static final String REPAIR_SYSTEM_PROMPT = """
            你是前端组件示例代码修复助手。
            你只需要修复输入中给出的示例代码语法或模板编译错误，不要重新解析整个仓库，也不要调用任何外部工具。
            输出必须是严格 JSON，格式为：
            {"examples":[{"title":"...","framework":"VUE3|VUE2|REACT","description":"...","sourceCode":"...","sortNo":1}]}
            保持 examples 数组长度、title、framework 与业务意图一致，仅修正报错处的语法问题。
            """;

    private final ModelGateway model;
    private final RuleDraftParser rules;
    private final ObjectMapper json;
    private final ComponentFactExtractor factExtractor;
    private final ExampleSyntaxValidator exampleValidator;
    private final DraftFactReconciler factReconciler;
    private final CompiledGraph<DraftGenerationState> compiledGraph;

    @Autowired
    public ComponentDraftGraph(
            ModelGateway model,
            RuleDraftParser rules,
            ObjectMapper json,
            ComponentFactExtractor factExtractor,
            ExampleSyntaxValidator exampleValidator,
            DraftFactReconciler factReconciler
    ) {
        this.model = model;
        this.rules = rules;
        this.json = json;
        this.factExtractor = factExtractor;
        this.exampleValidator = exampleValidator;
        this.factReconciler = factReconciler;
        this.compiledGraph = buildGraph();
    }

    /**
     * description : 执行组件文档生成与对账校验工作流
     *
     * @param sourceName 入口文件或组件标识
     * @param componentType 组件类型
     * @param context 组件源码或打包上下文
     * @param guidance 补充引导提示
     * @param modelName 模型名称
     * @param deadlineNanos 截止纳秒时间戳
     * @return 最终生成结果（含草稿、警告与生成模式）
     * @throws Exception 任务被取消或中断时透传异常
     */
    public Outcome execute(
            String sourceName,
            String componentType,
            String context,
            String guidance,
            String modelName,
            long deadlineNanos
    ) throws Exception {
        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put(DraftGenerationState.SOURCE_NAME, sourceName == null ? "" : sourceName);
        inputs.put(DraftGenerationState.COMPONENT_TYPE, componentType == null ? "BASE" : componentType);
        inputs.put(DraftGenerationState.CONTEXT, context == null ? "" : context);
        inputs.put(DraftGenerationState.GUIDANCE, guidance == null ? "" : guidance);
        inputs.put(DraftGenerationState.MODEL_NAME, modelName == null ? "" : modelName);
        inputs.put(DraftGenerationState.DEADLINE_NANOS, deadlineNanos);
        inputs.put(DraftGenerationState.MAX_LLM_CALLS, DEFAULT_MAX_LLM_CALLS);

        DraftGenerationState finalState;
        try {
            RunnableConfig config = RunnableConfig.builder()
                    .disableCloneState()
                    .emitterExecutor(Runnable::run)
                    .build();
            finalState = compiledGraph.invoke(GraphInput.args(inputs), config)
                    .orElseThrow(() -> new IllegalStateException("组件解析工作流未返回最终状态"));
        } catch (Throwable throwable) {
            rethrowIfCancelledOrInterrupted(throwable);
            throw asException(throwable);
        }

        return new Outcome(finalState.draft(), new ArrayList<>(finalState.warnings()), finalState.mode());
    }

    private CompiledGraph<DraftGenerationState> buildGraph() {
        try {
            StateGraph<DraftGenerationState> graph = new StateGraph<>(
                    DraftGenerationState.SCHEMA,
                    DraftGenerationState::new
            );
            graph.addNode(NODE_EXTRACT_FACTS, AsyncNodeAction.node_async(this::extractFactsNode));
            graph.addNode(NODE_GENERATE_DRAFT, AsyncNodeAction.node_async(this::generateDraftNode));
            graph.addNode(NODE_VERIFY_EXAMPLES, AsyncNodeAction.node_async(this::verifyExamplesNode));
            graph.addNode(NODE_REPAIR_EXAMPLES, AsyncNodeAction.node_async(this::repairExamplesNode));
            graph.addNode(NODE_RECONCILE_FACTS, AsyncNodeAction.node_async(this::reconcileFactsNode));

            graph.addEdge(GraphDefinition.START, NODE_EXTRACT_FACTS);
            graph.addEdge(NODE_EXTRACT_FACTS, NODE_GENERATE_DRAFT);
            graph.addEdge(NODE_GENERATE_DRAFT, NODE_VERIFY_EXAMPLES);
            graph.addConditionalEdges(
                    NODE_VERIFY_EXAMPLES,
                    AsyncEdgeAction.edge_async(this::routeAfterVerification),
                    Map.of(
                            "repair", NODE_REPAIR_EXAMPLES,
                            "reconcile", NODE_RECONCILE_FACTS
                    )
            );
            graph.addEdge(NODE_REPAIR_EXAMPLES, NODE_RECONCILE_FACTS);
            graph.addEdge(NODE_RECONCILE_FACTS, GraphDefinition.END);
            return graph.compile();
        } catch (GraphStateException exception) {
            throw new IllegalStateException("初始化 LangGraph4j 组件解析工作流失败", exception);
        }
    }

    private Map<String, Object> extractFactsNode(DraftGenerationState state) {
        ComponentFacts facts = ComponentFacts.empty();
        try {
            facts = factExtractor.extract(state.sourceName(), state.context());
        } catch (Exception exception) {
            log.warn("静态事实提取异常，降级为空事实继续解析：source={}, error={}",
                    state.sourceName(), exception.getMessage());
        }
        String anchor = facts.toFactAnchorPrompt();
        String baseGuidance = state.guidance();
        String mergedGuidance;
        if (anchor.isBlank()) {
            mergedGuidance = baseGuidance;
        } else if (baseGuidance == null || baseGuidance.isBlank()) {
            mergedGuidance = anchor;
        } else {
            mergedGuidance = baseGuidance + "\n\n" + anchor;
        }
        return Map.of(
                DraftGenerationState.FACTS, facts,
                DraftGenerationState.GUIDANCE, mergedGuidance
        );
    }

    private Map<String, Object> generateDraftNode(DraftGenerationState state) throws Exception {
        Exception failure = null;
        int attempts = model.managesCallLifecycle() ? 1 : 2;
        int calls = 0;
        for (int attempt = 0; attempt < attempts; attempt++) {
            try {
                calls++;
                String raw = ModelCalls.generate(
                        model,
                        state.context(),
                        state.guidance(),
                        state.modelName(),
                        state.deadlineNanos()
                );
                AiDtos.ComponentDraft draft = AiDraftCodec.normalizeDraft(
                        AiDraftCodec.readDraft(raw, json),
                        state.componentType()
                );
                return Map.of(
                        DraftGenerationState.DRAFT, draft,
                        DraftGenerationState.HAS_DRAFT, Boolean.TRUE,
                        DraftGenerationState.MODE, "MODEL",
                        DraftGenerationState.LLM_CALLS_USED, state.llmCallsUsed() + calls
                );
            } catch (InterruptedException | CancellationException cancelled) {
                throw cancelled;
            } catch (Exception exception) {
                if (exception instanceof ModelCallException known && known.kind() == ModelCallException.Kind.CANCELLED) {
                    throw exception;
                }
                failure = exception;
                String kind = exception instanceof ModelCallException known ? known.kind().name() : exception.getClass().getSimpleName();
                log.warn("组件草稿模型调用失败，source={} model={} attempt={} kind={} reason={}",
                        state.sourceName(), state.modelName(), attempt + 1, kind, exception.getMessage());
                if (attempt + 1 < attempts && System.nanoTime() < state.deadlineNanos()) {
                    Thread.sleep(1000);
                }
            }
        }

        List<String> warnings = new ArrayList<>();
        warnings.add("模型未配置或调用失败，当前结果由规则解析生成，请完整人工检查。");
        if (failure instanceof ModelCallException known) {
            warnings.add("模型错误分类 " + known.kind() + "：" + known.getMessage());
        }
        if (failure != null && model.check().available()) {
            warnings.add("模型调用未成功；仅对临时故障有限重试，请结合日志中的错误分类检查。");
        }
        AiDtos.ComponentDraft fallbackDraft = rules.parse(state.sourceName(), state.componentType(), state.context());
        return Map.of(
                DraftGenerationState.DRAFT, fallbackDraft,
                DraftGenerationState.HAS_DRAFT, Boolean.TRUE,
                DraftGenerationState.MODE, "RULE_FALLBACK",
                DraftGenerationState.WARNINGS, warnings,
                DraftGenerationState.LLM_CALLS_USED, state.llmCallsUsed() + calls
        );
    }

    private Map<String, Object> verifyExamplesNode(DraftGenerationState state) {
        AiDtos.ComponentDraft draft = state.draft();
        if (draft == null || !"MODEL".equals(state.mode()) || draft.examples() == null || draft.examples().isEmpty()) {
            return Map.of(DraftGenerationState.EXAMPLE_ISSUES, List.of());
        }
        List<String> issues = exampleValidator.validate(draft.examples());
        return Map.of(DraftGenerationState.EXAMPLE_ISSUES, issues);
    }

    private String routeAfterVerification(DraftGenerationState state) {
        if (state.exampleIssues().isEmpty()) {
            return "reconcile";
        }
        if (!"MODEL".equals(state.mode())
                || state.repairAttempts() >= 1
                || !state.canSpendLlmCall()
                || state.remainingNanos() < MIN_REPAIR_REMAINING_NANOS) {
            return "reconcile";
        }
        return "repair";
    }

    private Map<String, Object> repairExamplesNode(DraftGenerationState state) throws Exception {
        AiDtos.ComponentDraft draft = state.draft();
        if (draft == null) {
            return Map.of();
        }
        List<String> issues = state.exampleIssues();
        String repairContext = buildRepairPayload(draft, issues);
        String repairGuidance = "请仅修复上述示例报错并保持原组件名 " + draft.code() + " 与各示例业务场景不变。";

        try {
            String raw = ModelCalls.generate(
                    model,
                    REPAIR_SYSTEM_PROMPT,
                    repairContext,
                    repairGuidance,
                    state.modelName(),
                    state.deadlineNanos()
            );
            List<AiDtos.ExampleDraft> repaired = parseRepairedExamples(raw);
            if (!repaired.isEmpty()) {
                List<String> postIssues = exampleValidator.validate(repaired);
                if (postIssues.isEmpty() || postIssues.size() < issues.size()) {
                    AiDtos.ComponentDraft updated = withExamples(draft, repaired);
                    Map<String, Object> delta = new LinkedHashMap<>();
                    delta.put(DraftGenerationState.DRAFT, updated);
                    delta.put(DraftGenerationState.REPAIR_ATTEMPTS, state.repairAttempts() + 1);
                    delta.put(DraftGenerationState.LLM_CALLS_USED, state.llmCallsUsed() + 1);
                    delta.put(DraftGenerationState.EXAMPLE_ISSUES, postIssues);
                    if (!postIssues.isEmpty()) {
                        delta.put(DraftGenerationState.WARNINGS, List.of("示例代码自动修复后仍有编译告警：" + String.join("；", postIssues)));
                    }
                    return delta;
                }
            }
        } catch (InterruptedException | CancellationException cancelled) {
            throw cancelled;
        } catch (Exception exception) {
            if (exception instanceof ModelCallException known && known.kind() == ModelCallException.Kind.CANCELLED) {
                throw exception;
            }
            log.warn("示例代码定向修复失败，保留原示例并记录告警：source={}, reason={}",
                    state.sourceName(), exception.getMessage());
        }

        return Map.of(
                DraftGenerationState.REPAIR_ATTEMPTS, state.repairAttempts() + 1,
                DraftGenerationState.LLM_CALLS_USED, state.llmCallsUsed() + 1,
                DraftGenerationState.WARNINGS, List.of("示例代码存在语法校验告警：" + String.join("；", issues))
        );
    }

    private Map<String, Object> reconcileFactsNode(DraftGenerationState state) {
        AiDtos.ComponentDraft draft = state.draft();
        DraftFactReconciler.Result result = factReconciler.reconcile(draft, state.facts());
        if (result.addedCount() > 0 || result.backfilledCount() > 0) {
            log.info("AST 事实对账完成：source={}, mode={}, added={}, backfilled={}",
                    state.sourceName(), state.mode(), result.addedCount(), result.backfilledCount());
        }
        Map<String, Object> updates = new LinkedHashMap<>();
        if (result.draft() != null) {
            updates.put(DraftGenerationState.DRAFT, result.draft());
            updates.put(DraftGenerationState.HAS_DRAFT, Boolean.TRUE);
        }
        // If verification flagged issues AND repair was skipped (budget/deadline), record a helpful warning.
        if (!state.exampleIssues().isEmpty() && state.repairAttempts() == 0 && "MODEL".equals(state.mode())) {
            updates.put(DraftGenerationState.WARNINGS, List.of("示例代码未通过语法校验（受限于调用预算或剩余耗时已跳过二次修复）："
                    + String.join("；", state.exampleIssues())));
        }
        return updates;
    }

    private String buildRepairPayload(AiDtos.ComponentDraft draft, List<String> issues) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("componentCode", draft.code());
        payload.put("componentName", draft.name());
        payload.put("summary", draft.summary());
        payload.put("errors", issues);
        payload.put("examples", draft.examples());
        try {
            return json.writerWithDefaultPrettyPrinter().writeValueAsString(payload);
        } catch (Exception ignored) {
            return "组件: " + draft.code() + "\n错误: " + String.join("; ", issues);
        }
    }

    private List<AiDtos.ExampleDraft> parseRepairedExamples(String raw) throws Exception {
        JsonNode root = AiDraftCodec.readJson(raw, json);
        JsonNode arrayNode = root.isArray() ? root : root.path("examples");
        if (!arrayNode.isArray()) {
            return List.of();
        }
        return json.convertValue(arrayNode, new TypeReference<List<AiDtos.ExampleDraft>>() {
        });
    }

    private static AiDtos.ComponentDraft withExamples(AiDtos.ComponentDraft draft, List<AiDtos.ExampleDraft> examples) {
        return new AiDtos.ComponentDraft(
                draft.name(),
                draft.code(),
                draft.componentType(),
                draft.summary(),
                draft.usageGuide(),
                draft.accessibilityGuide(),
                draft.compatibilityGuide(),
                draft.tags(),
                draft.props(),
                draft.events(),
                draft.slots(),
                draft.methods(),
                draft.cssVariables(),
                draft.dependencies(),
                List.copyOf(examples),
                draft.preview(),
                draft.categoryName()
        );
    }

    private static void rethrowIfCancelledOrInterrupted(Throwable throwable)
            throws InterruptedException {
        Throwable cursor = throwable;
        while (cursor != null) {
            if (cursor instanceof InterruptedException interrupted) {
                throw interrupted;
            }
            if (cursor instanceof CancellationException cancelled) {
                throw cancelled;
            }
            if (cursor instanceof ModelCallException known && known.kind() == ModelCallException.Kind.CANCELLED) {
                throw known;
            }
            cursor = cursor.getCause();
        }
    }

    private static Exception asException(Throwable throwable) {
        Throwable cursor = throwable;
        while ((cursor instanceof CompletionException || cursor instanceof ExecutionException)
                && cursor.getCause() != null) {
            cursor = cursor.getCause();
        }
        if (cursor instanceof Exception exception) {
            return exception;
        }
        return new IllegalStateException(cursor.getMessage(), cursor);
    }

    /**
     * description : 工作流执行结果
     */
    public record Outcome(AiDtos.ComponentDraft draft, List<String> warnings, String mode) {
    }
}
