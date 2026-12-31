package com.company.componenthub.ai.application;

import com.company.componenthub.ai.dto.AiDtos;
import com.company.componenthub.ai.extraction.JavaStaticFactExtractor;
import com.company.componenthub.ai.graph.ComponentDraftGraph;
import com.company.componenthub.ai.graph.DraftFactReconciler;
import com.company.componenthub.ai.graph.ExampleSyntaxValidator;
import com.company.componenthub.ai.model.ModelGateway;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 为手动解析和自动扫描提供同一套基于 LangGraph4j 的草稿生成、AST 事实对账、示例校验与规则兜底逻辑。
 * 不处理任务状态、仓库发现、预览构建或数据库保存，调用方负责这些流程。
 */
@Component
public class AiDraftGenerator {
    private final ComponentDraftGraph graph;

    /** 兼容非 Spring 单测的轻量构造器，内部组装纯 Java 提取与基础校验工作流图。 */
    public AiDraftGenerator(ModelGateway model, RuleDraftParser rules, ObjectMapper json) {
        this(new ComponentDraftGraph(
                model,
                rules,
                json,
                new JavaStaticFactExtractor(),
                ExampleSyntaxValidator.javaOnly(),
                new DraftFactReconciler()
        ));
    }

    /** Spring 主构造器，注入带受控 Node AST 提取与编译校验的 LangGraph4j 工作流图。 */
    @Autowired
    public AiDraftGenerator(ComponentDraftGraph graph) {
        this.graph = graph;
    }

    /** 返回草稿、需人工核对的警告及生成模式。警告列表供流程继续追加预览说明。 */
    public record Generated(AiDtos.ComponentDraft draft, List<String> warnings, String mode) { }

    /**
     * 在给定截止时间内通过 LangGraph4j 状态图生成组件草稿。
     *
     * @param sourceName 规则兜底与 AST 解析使用的组件文件名
     * @param componentType 组件类型
     * @param context 已收集的源码上下文
     * @param guidance 分类等调用方补充要求
     * @param modelName 已校验的模型编码
     * @param deadline 旧网关使用的单调时钟截止值
     * @return 解析结果及生成模式
     */
    public Generated generate(String sourceName, String componentType, String context, String guidance,
                              String modelName, long deadline) throws Exception {
        ComponentDraftGraph.Outcome outcome = graph.execute(sourceName, componentType, context, guidance, modelName, deadline);
        return new Generated(outcome.draft(), outcome.warnings(), outcome.mode());
    }
}
