package com.company.componenthub.ai.graph;

import com.company.componenthub.ai.dto.AiDtos;
import com.company.componenthub.ai.extraction.ComponentFacts;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DraftFactReconcilerTest {
    private final DraftFactReconciler reconciler = new DraftFactReconciler();

    @Test
    void mergesMissingFactsAndBackfillsUnknownTypesWithoutOverwritingSemantics() {
        AiDtos.ComponentDraft llmDraft = new AiDtos.ComponentDraft(
                "搜索栏",
                "SearchBar",
                "BASE",
                "用于列表顶部条件检索",
                "按需传入表单配置",
                "",
                "",
                List.of("搜索"),
                List.of(new AiDtos.PropDraft("modelValue", "当前查询关键词", "unknown", "", false, "", "1.0.0", 1)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                "数据录入"
        );

        ComponentFacts facts = new ComponentFacts(
                "VUE3",
                List.of(
                        new ComponentFacts.PropFact("modelValue", "string", true, "''", ""),
                        new ComponentFacts.PropFact("placeholder", "string", false, "'请输入'", "")
                ),
                List.of(new ComponentFacts.EventFact("search", "keyword: string", "void")),
                List.of(new ComponentFacts.SlotFact("extra", "loading")),
                List.of(new ComponentFacts.MethodFact("clear", "", "void")),
                List.of(new ComponentFacts.CssVarFact("--search-height", "32px")),
                List.of("element-plus", "vue"),
                "NODE_AST"
        );

        DraftFactReconciler.Result result = reconciler.reconcile(llmDraft, facts);
        AiDtos.ComponentDraft merged = result.draft();

        assertThat(result.backfilledCount()).isEqualTo(1);
        assertThat(result.addedCount()).isEqualTo(7);
        assertThat(merged.props()).hasSize(2);
        assertThat(merged.props().get(0).description()).isEqualTo("当前查询关键词");
        assertThat(merged.props().get(0).dataType()).isEqualTo("string");
        assertThat(merged.props().get(0).required()).isTrue();
        assertThat(merged.props().get(1).name()).isEqualTo("placeholder");
        assertThat(merged.events()).extracting(AiDtos.EventDraft::name).containsExactly("search");
        assertThat(merged.slots()).extracting(AiDtos.SlotDraft::name).containsExactly("extra");
        assertThat(merged.methods()).extracting(AiDtos.MethodDraft::name).containsExactly("clear");
        assertThat(merged.cssVariables()).extracting(AiDtos.CssVariableDraft::name).containsExactly("--search-height");
        assertThat(merged.dependencies()).extracting(AiDtos.DependencyDraft::packageName).containsExactly("element-plus", "vue");
        assertThat(merged.dependencies()).extracting(AiDtos.DependencyDraft::dependencyType).containsExactly("RUNTIME", "PEER");
    }

    @Test
    void convertsModelAndLegacyDependencyTypesAtTheDraftBoundary() {
        var types = java.util.stream.Stream.of("NPM", " runtime ", "peer", "peerDependencies", "style", "CSS", null, "OTHER")
                .map(type -> new AiDtos.DependencyDraft("test", "^1", type, true, "", 1).dependencyType()).toList();
        assertThat(types).containsExactly("RUNTIME", "RUNTIME", "PEER", "PEER", "STYLE", "STYLE", "RUNTIME", "RUNTIME");
    }

    @Test
    void avoidsDuplicatingReactCallbackPropAlreadyDocumentedAsEvent() {
        AiDtos.ComponentDraft llmDraft = new AiDtos.ComponentDraft(
                "提示框",
                "AlertBox",
                "BASE",
                "提示反馈框",
                "",
                "",
                "",
                List.of(),
                List.of(new AiDtos.PropDraft("title", "标题", "string", "", true, "", "1.0.0", 1)),
                List.of(new AiDtos.EventDraft("onClose", "关闭回调", "", "点击关闭图标", "void", "1.0.0", 1)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                ""
        );

        ComponentFacts facts = new ComponentFacts(
                "REACT",
                List.of(
                        new ComponentFacts.PropFact("title", "string", true, "", ""),
                        new ComponentFacts.PropFact("onClose", "() => void", false, "", "")
                ),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                "NODE_AST"
        );

        DraftFactReconciler.Result result = reconciler.reconcile(llmDraft, facts);
        assertThat(result.draft().props()).extracting(AiDtos.PropDraft::name).containsExactly("title");
        assertThat(result.addedCount()).isZero();
    }
}
