package com.company.componenthub.ai.application;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * description : 判断仓库中的文件是否为可解析的组件文件
 * 仓库里并不是所有 Vue 文件都是组件：页面、布局、应用入口、示例与测试文件都应跳过，
 * 模型识别结果与目录兜底扫描结果都必须经过这里的判定
 */
public final class ComponentFileDetector {
    /**
     * 扫描时读取单个文件内容的上限，超过则不读取内容
     */
    public static final long MAX_READ_BYTES = 512 * 1024;

    /**
     * 遍历时直接剪枝的目录：依赖、构建产物与静态资源，不属于仓库源码范围
     */
    private static final Set<String> PRUNED_DIRECTORIES = Set.of(
            "node_modules", ".component-hub-preview", "dist", "build", "out", "target", "coverage", "vendor",
            ".git", ".github", ".idea", ".vscode", ".storybook", "storybook",
            "public", "static", "assets");

    /**
     * 属于仓库源码、但按约定不作为组件来源的目录
     */
    private static final Set<String> NON_COMPONENT_DIRECTORIES = Set.of(
            "__tests__", "__mocks__", "__snapshots__", "test", "tests", "e2e", "cypress",
            "mock", "mocks", "fixture", "fixtures", "demo", "demos", "example", "examples",
            "docs", "doc", "playground", "stories", "__stories__", "__fixtures__", "storybook-static");

    private static final List<String> SUPPORTED_EXTENSIONS = List.of(".vue", ".tsx", ".jsx");

    /**
     * 明确属于测试或示例的文件后缀
     */
    private static final List<String> EXCLUDED_FILE_SUFFIXES = List.of(
            ".spec.vue", ".test.vue", ".stories.vue", ".story.vue", ".mock.vue", ".config.vue",
            ".spec.tsx", ".test.tsx", ".stories.tsx", ".story.tsx", ".mock.tsx", ".config.tsx",
            ".spec.jsx", ".test.jsx", ".stories.jsx", ".story.jsx", ".mock.jsx", ".config.jsx");

    /**
     * 仓库根目录或 src 直属的应用入口文件名
     */
    private static final Set<String> APPLICATION_ENTRY_NAMES = Set.of(
            "app.vue", "main.vue", "index.vue",
            "app.tsx", "main.tsx", "index.tsx",
            "app.jsx", "main.jsx", "index.jsx");

    /**
     * 组件约定目录：放在这些目录下的组件源码文件按约定就是组件
     */
    private static final Set<String> COMPONENT_DIRECTORIES = Set.of("components", "widgets", "blocks", "ui");

    /**
     * 组件模板标记
     */
    private static final Pattern TEMPLATE = Pattern.compile("<template[\\s>]", Pattern.CASE_INSENSITIVE);

    /**
     * React JSX 视图标记
     */
    private static final Pattern REACT_JSX = Pattern.compile(
            "</[A-Za-z][\\w.:-]*\\s*>|<[A-Za-z][\\w.:-]*+(?:\\s[^<]{0,4096}?)?/\\s*>|<>|\\b(?:React\\.)?createElement\\s*\\(");

    /**
     * 组件对外接口标记：不在组件目录时以此区分组件与页面
     */
    private static final Pattern COMPONENT_API = Pattern.compile(
            "defineProps|defineEmits|defineExpose|defineSlots|defineOptions|defineModel|<slot|props\\s*:|emits\\s*:",
            Pattern.CASE_INSENSITIVE);

    /**
     * React 组件接口标记
     */
    private static final Pattern REACT_COMPONENT_API = Pattern.compile(
            "Props\\b|forwardRef|useImperativeHandle|React\\.FC|FC<|\\bmemo\\(|children\\b");

    private static final Pattern HTML_COMMENT = Pattern.compile("(?s)<!--.*?-->");
    private static final Pattern REACT_EXPORT = Pattern.compile(
            "\\bexport\\s+(?:default\\b|(?:async\\s+)?(?:function\\s*\\*?|class|const|let|var)\\s+[A-Z_$]|\\{[^}]*\\b[A-Z])"
            + "|\\b(?:module\\.exports|exports\\.[A-Z]\\w*)\\s*=");
    private static final Pattern RENDER_FUNCTION = Pattern.compile(
            "\\brender\\s*(?:\\(|:\\s*(?:function\\b|\\())|\\breturn\\s*\\(\\s*\\)\\s*=>\\s*h\\s*\\(");
    private static final Pattern ROUTE_FILE = Pattern.compile(
            "(?:^|/)(?:pages|views|layouts|app)/(?:.*/)?(?:page|layout|loading|error|not-found|_app|_document|.*(?:page|layout))\\.(?:tsx|jsx|vue)$");
    private static final Pattern NON_RUNTIME = Pattern.compile(
            "(?s)/\\*.*?\\*/|(?m)^\\h*//[^\\r\\n]*");

    /** 复核只发送固定特征，不将候选源码或注释作为模型指令。 */
    static String evidence(String path, String content) {
        boolean vue = path.toLowerCase(Locale.ROOT).endsWith(".vue");
        boolean api = (vue ? COMPONENT_API : REACT_COMPONENT_API).matcher(content).find();
        return (vue ? "Vue" : "React") + (inComponentDirectory(path) ? " 组件目录" : " 普通目录")
                + (api ? " 有组件接口" : "") + (vue && !TEMPLATE.matcher(content).find() ? " 渲染函数" : "");
    }

    private ComponentFileDetector() {
    }

    /**
     * description : 判定结果
     *
     * @param component 是否为组件文件
     * @param reason 判定说明，非组件时用于日志
     */
    public record Decision(boolean component, String reason) {
        /**
         * description : 构造组件判定
         *
         * @return 判定结果
         */
        static Decision yes() {
            return new Decision(true, "识别为组件文件");
        }

        /**
         * description : 构造非组件判定
         *
         * @param reason 跳过原因
         * @return 判定结果
         */
        static Decision no(String reason) {
            return new Decision(false, reason);
        }
    }

    /**
     * description : 判断目录是否需要在遍历时剪枝，供目录遍历使用
     *
     * @param name 目录名
     * @return 是否剪枝
     */
    public static boolean isPrunedDirectory(String name) {
        String normalized = String.valueOf(name).trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) return false;
        // 隐藏目录（.git/.idea 等）一律剪枝
        return normalized.startsWith(".") || PRUNED_DIRECTORIES.contains(normalized);
    }

    /**
     * description : 判断文件扩展名是否为受支持的组件源码格式（.vue / .tsx / .jsx）
     *
     * @param relativePath 仓库相对路径
     * @return 是否为受支持的组件文件扩展名
     */
    public static boolean hasComponentExtension(String relativePath) {
        String lower = String.valueOf(relativePath == null ? "" : relativePath).trim().toLowerCase(Locale.ROOT);
        for (String ext : SUPPORTED_EXTENSIONS) {
            if (lower.endsWith(ext)) return true;
        }
        return false;
    }

    /**
     * description : 仅按路径判断是否可能是组件文件，用于避免无谓的文件读取
     *
     * @param relativePath 仓库相对路径
     * @return 是否可能是组件文件
     */
    public static boolean isScannablePath(String relativePath) {
        return pathRejection(relativePath) == null;
    }

    /**
     * description : 结合路径与文件内容判定是否为组件文件
     *
     * @param relativePath 仓库相对路径
     * @param content 文件内容，无法读取时传 null
     * @return 判定结果
     */
    public static Decision inspect(String relativePath, String content) {
        String rejection = pathRejection(relativePath);
        if (rejection != null) return Decision.no(rejection);
        String text = content == null ? "" : content;
        if (text.isBlank()) return Decision.no("文件内容为空或无法读取");
        String lower = relativePath.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (!inComponentDirectory(relativePath) && ROUTE_FILE.matcher(lower).find()) {
            return Decision.no("路由或布局入口，更像页面");
        }
        text = HTML_COMMENT.matcher(text).replaceAll(" ");
        if (lower.endsWith(".tsx") || lower.endsWith(".jsx")) {
            text = NON_RUNTIME.matcher(text).replaceAll(" ");
            if (!REACT_EXPORT.matcher(text).find()) return Decision.no("没有可挂载的组件导出");
            if (!REACT_JSX.matcher(text).find()) return Decision.no("没有 JSX 渲染节点，不是 React 组件");
            if (!inComponentDirectory(relativePath) && !REACT_COMPONENT_API.matcher(text).find()) {
                return Decision.no("不在组件目录且缺少 Props/forwardRef 等 React 组件接口，更像页面或普通源码");
            }
            return Decision.yes();
        }
        if (!TEMPLATE.matcher(text).find() && !(text.contains("<script") && RENDER_FUNCTION.matcher(text).find())) {
            return Decision.no("没有 <template> 或可识别的渲染函数");
        }
        if (!inComponentDirectory(relativePath) && !COMPONENT_API.matcher(text).find()) {
            return Decision.no("不在组件目录且没有 defineProps/defineEmits/slot 等组件接口，更像页面或普通源码");
        }
        return Decision.yes();
    }

    /**
     * description : 判断文件是否位于组件约定目录下
     *
     * @param relativePath 仓库相对路径
     * @return 是否位于组件目录
     */
    public static boolean inComponentDirectory(String relativePath) {
        String path = String.valueOf(relativePath == null ? "" : relativePath).replace('\\', '/');
        String[] segments = path.split("/");
        for (int index = 0; index < segments.length - 1; index++) {
            if (COMPONENT_DIRECTORIES.contains(segments[index].toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    /**
     * description : 按路径规则给出拒绝原因
     *
     * @param relativePath 仓库相对路径
     * @return 拒绝原因，通过时为 null
     */
    private static String pathRejection(String relativePath) {
        String path = String.valueOf(relativePath == null ? "" : relativePath).trim().replace('\\', '/');
        while (path.startsWith("/")) path = path.substring(1);
        if (path.isEmpty()) return "路径为空";
        String lower = path.toLowerCase(Locale.ROOT);
        if (!hasComponentExtension(lower)) return "不是 .vue/.tsx/.jsx 组件源码";
        String[] segments = path.split("/");
        if (segments.length < 2) return "位于仓库根目录，更像示例或应用入口";
        String fileName = segments[segments.length - 1].toLowerCase(Locale.ROOT);
        for (int index = 0; index < segments.length - 1; index++) {
            String segment = segments[index].toLowerCase(Locale.ROOT);
            if (PRUNED_DIRECTORIES.contains(segment) || NON_COMPONENT_DIRECTORIES.contains(segment)) {
                return "位于 " + segments[index] + " 目录，按仓库约定不作为组件";
            }
        }
        if (fileName.matches(".*[.](?:demo|example|cy|e2e|fixture)[.](?:vue|jsx|tsx)")) {
            return "文件名属于测试或示例文件";
        }
        for (String suffix : EXCLUDED_FILE_SUFFIXES) {
            if (fileName.endsWith(suffix)) return "文件名属于测试或示例文件";
        }
        // 组件入口至少位于一级子目录中：src/index.vue、src/App.vue 这类是应用入口
        boolean shallow = segments.length == 2 && "src".equalsIgnoreCase(segments[0]);
        if (shallow && APPLICATION_ENTRY_NAMES.contains(fileName)) return "src 直属的应用入口文件";
        return null;
    }
}
