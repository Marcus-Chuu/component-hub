package com.company.componenthub.ai.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * description : 组件文件判定规则测试
 */
class ComponentFileDetectorTest {
    /**
     * description : 构造带组件接口的 SFC 内容
     *
     * @return 源码
     */
    private static String componentSource() {
        return """
                <script setup lang="ts">
                const props = defineProps<{ label?: string }>()
                </script>
                <template><button>{{ props.label }}</button></template>
                """;
    }

    @Test
    void acceptsComponentsUnderComponentsDirectory() {
        assertThat(ComponentFileDetector.inspect("src/components/DataCard/index.vue", componentSource()).component()).isTrue();
        assertThat(ComponentFileDetector.inspect("src/components/StatusTag/index.vue", componentSource()).component()).isTrue();
        assertThat(ComponentFileDetector.inspect("packages/ui/src/components/Card.vue", componentSource()).component()).isTrue();
        // 组件目录下按约定就是组件，即使没有显式接口
        assertThat(ComponentFileDetector.inspect("src/components/Logo.vue", "<template><img src=\"/logo.svg\" /></template>").component()).isTrue();
    }

    @Test
    void acceptsComponentsOutsideComponentsDirectoryOnlyWithComponentApi() {
        assertThat(ComponentFileDetector.inspect("packages/ui/src/Button.vue", componentSource()).component()).isTrue();
        assertThat(ComponentFileDetector.inspect("src/shared/SearchBox.vue",
                "<template><input /><slot /></template>").component()).isTrue();
        assertThat(ComponentFileDetector.inspect("src/shared/Panel.vue",
                "<script>export default { props: { title: String } }</script><template><h3>{{ title }}</h3></template>")
                .component()).isTrue();
    }

    @Test
    void rejectsPagesAndLayouts() {
        ComponentFileDetector.Decision page = ComponentFileDetector.inspect("src/views/OrderList.vue",
                "<script setup>const router = useRouter()\nrouter.push({ name: 'OrderDetail' })</script>\n<template><div class=\"page\" /></template>");
        assertThat(page.component()).isFalse();
        assertThat(page.reason()).contains("更像页面");

        ComponentFileDetector.Decision layout = ComponentFileDetector.inspect("src/layouts/BasicLayout.vue",
                "<template><div class=\"layout\"><router-view /></div></template>");
        assertThat(layout.component()).isFalse();
    }

    @Test
    void rejectsNonVueAndRootFiles() {
        assertThat(ComponentFileDetector.inspect("src/utils/date.ts", "export const format = () => ''").reason())
                .isEqualTo("不是 .vue/.tsx/.jsx 组件源码");
        assertThat(ComponentFileDetector.inspect("Button.vue", componentSource()).reason()).contains("仓库根目录");
        assertThat(ComponentFileDetector.inspect("src/App.vue", componentSource()).reason()).contains("应用入口");
        assertThat(ComponentFileDetector.inspect("src/index.vue", componentSource()).component()).isFalse();
        assertThat(ComponentFileDetector.inspect("src/main.tsx", "export const Main = () => <App />;").reason()).contains("应用入口");
    }

    @Test
    void acceptsReactTsxAndJsxComponentsWhileRejectingNonComponentHooks() {
        String reactBtn = "export interface ButtonProps { label: string; }\nexport const Button = ({ label }: ButtonProps) => <button>{label}</button>;";
        assertThat(ComponentFileDetector.inspect("src/components/Button/index.tsx", reactBtn).component()).isTrue();
        assertThat(ComponentFileDetector.inspect("src/features/SharedBadge.tsx", reactBtn).component()).isTrue();
        String reactPage = "export const OrderPage = () => <main>Order</main>;";
        assertThat(ComponentFileDetector.inspect("src/pages/OrderPage.tsx", reactPage).component()).isFalse();
        assertThat(ComponentFileDetector.inspect("src/components/Button/Button.test.tsx", reactBtn).component()).isFalse();
        assertThat(ComponentFileDetector.inspect("src/components/useHelper.tsx", "export function useHelper() { return 1; }").component()).isFalse();
    }

    @Test
    void rejectsExamplesTestsAndBuildOutput() {
        assertThat(ComponentFileDetector.inspect("examples/BasicButton.vue", componentSource()).reason()).contains("examples 目录");
        assertThat(ComponentFileDetector.inspect("docs/demo/Tag.vue", componentSource()).component()).isFalse();
        assertThat(ComponentFileDetector.inspect("node_modules/nimbus-ui/index.vue", componentSource()).component()).isFalse();
        assertThat(ComponentFileDetector.inspect("dist/assets/Button.vue", componentSource()).component()).isFalse();
        assertThat(ComponentFileDetector.inspect("src/components/Button/Button.spec.vue", componentSource()).reason())
                .isEqualTo("文件名属于测试或示例文件");
        assertThat(ComponentFileDetector.inspect("src/components/Button/Button.stories.vue", componentSource()).component()).isFalse();
    }

    @Test
    void rejectsFilesWithoutTemplateOrContent() {
        assertThat(ComponentFileDetector.inspect("src/components/Button/index.vue",
                "<script setup>export default { name: 'Button' }</script>").reason()).contains("没有 <template>");
        assertThat(ComponentFileDetector.inspect("src/components/Button/index.vue", null).reason()).contains("内容为空");
        assertThat(ComponentFileDetector.inspect("src/components/Button/index.vue", "  ").component()).isFalse();
    }

    @Test
    void recognizesDirectoriesToPruneWhileWalking() {
        assertThat(ComponentFileDetector.isPrunedDirectory("node_modules")).isTrue();
        assertThat(ComponentFileDetector.isPrunedDirectory(".git")).isTrue();
        assertThat(ComponentFileDetector.isPrunedDirectory("dist")).isTrue();
        assertThat(ComponentFileDetector.isPrunedDirectory("components")).isFalse();
        // 示例目录属于源码范围，遍历时不剪枝，但要按"非组件目录"记入跳过数量
        assertThat(ComponentFileDetector.isPrunedDirectory("examples")).isFalse();
        assertThat(ComponentFileDetector.inspect("examples/BasicUsage.vue", "<template><div /></template>").component()).isFalse();
        assertThat(ComponentFileDetector.isPrunedDirectory("DataCard")).isFalse();
    }

    @Test
    void filtersCandidatePathsWithoutReadingContent() {
        assertThat(ComponentFileDetector.isScannablePath("src/components/DataCard/index.vue")).isTrue();
        assertThat(ComponentFileDetector.isScannablePath("src/utils/date.ts")).isFalse();
        assertThat(ComponentFileDetector.isScannablePath("src/components/DataCard/types.ts")).isFalse();
        assertThat(ComponentFileDetector.isScannablePath("test/Button.vue")).isFalse();
    }

    @Test void rejectsFalsePositivesButAcceptsVueRenderAndReactWrappers() {
        assertThat(ComponentFileDetector.inspect("src/components/format.tsx",
                "export const MapValues = <T>(input: Array<T>) => input;").component()).isFalse();
        assertThat(ComponentFileDetector.inspect("src/components/columns.jsx",
                "export const columns = [{render: () => <span/>}]").component()).isFalse();
        assertThat(ComponentFileDetector.inspect("src/components/Empty.vue",
                "<!-- <template>旧入口</template> --><script>export default {}</script>").component()).isFalse();
        assertThat(ComponentFileDetector.inspect("app/accounts/page.tsx",
                "export default function Page(props: Props){return <PageView/>}").component()).isFalse();
        assertThat(ComponentFileDetector.inspect("src/components/X.cy.tsx",
                "export default () => <Button/>").component()).isFalse();
        assertThat(ComponentFileDetector.inspect("src/components/Icon.vue",
                "<script>export default { render(h){return h('span')} }</script>").component()).isTrue();
        assertThat(ComponentFileDetector.inspect("src/components/Search.tsx",
                "export const Search = () => <input onChange={e => update(e.target.value)} />").component()).isTrue();
        assertThat(ComponentFileDetector.inspect("src/features/Status.tsx",
                "export const Status = memo((props: StatusProps) => <span>{props.title}</span>)").component()).isTrue();
        assertThat(ComponentFileDetector.inspect("src/views/Order/components/Toolbar.jsx",
                "export default function Toolbar() { return <button/> }").component()).isTrue();
    }
}
