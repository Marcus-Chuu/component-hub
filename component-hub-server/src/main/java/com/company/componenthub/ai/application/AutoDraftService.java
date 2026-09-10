package com.company.componenthub.ai.application;

import com.company.componenthub.ai.dto.AiDtos;
import com.company.componenthub.ai.infrastructure.mapper.AutoDraftMapper;
import com.company.componenthub.ai.model.ModelGateway;
import com.company.componenthub.ai.tools.RepoFileReader;
import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.component.dto.AdminComponentDtos;
import com.company.componenthub.component.application.AdminComponentService;
import com.company.componenthub.repository.dto.RepositoryDtos;
import com.company.componenthub.repository.application.RepositoryService;
import com.company.componenthub.repository.application.RepositoryWorktreeService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * 定时自动生成组件草稿：遍历启用仓库，由模型通过工具识别组件入口，
 * 逐个生成结构化草稿并按配置策略（跳过/覆盖）保存
 */
@Service
public class AutoDraftService {
    private static final String DISCOVERY_SYSTEM_PROMPT = """
            你是企业前端组件库扫描器。你的任务是通过工具遍历组件仓库，找出所有组件入口文件。
            请先调用 scan_repo_files 工具遍历仓库（从根目录开始，必要时指定子目录继续扫描），再结合路径和文件内容判断哪些是独立组件：
            - 组件入口通常是 src/components/<Name>/index.vue 或类似约定的 Vue 单文件组件；
            - 排除公共工具、页面、布局、样式入口等非组件文件；
            - 对不确定的文件可调用 read_repo_file 查看内容后再判断。
            只返回一个 JSON 数组，不要 Markdown 代码块，不要输出其他内容。每个元素格式：
            [{"path": "src/components/Button/index.vue", "name": "Button"}]
            path 为仓库内相对路径，name 为组件英文名（字母开头，与入口目录或组件定义一致）。
            """;

    /**
     * 自动草稿数据访问
     */
    private final AutoDraftMapper autoDraftMapper;

    /**
     * 模型网关
     */
    private final ModelGateway modelGateway;

    /**
     * 规则解析器
     */
    private final RuleDraftParser ruleParser;

    /**
     * 预览组装器
     */
    private final PreviewAssembler previewAssembler;

    /**
     * 预览第三方依赖打包器
     */
    private final PreviewVendorBundler previewBundle;

    /**
     * JSON 序列化器
     */
    private final ObjectMapper objectMapper;

    /**
     * 组件管理服务
     */
    private final AdminComponentService adminComponentService;

    /**
     * 自动草稿配置
     */
    private final AutoDraftProperties properties;

    /**
     * 仓库工作区服务
     */
    private final RepositoryWorktreeService repositoryWorktreeService;

    /**
     * 仓库服务
     */
    private final RepositoryService repositoryService;

    /**
     * 任务超时时间
     */
    private final Duration taskTimeout;

    /**
     * 上下文大小上限（字节）
     */
    private final int maxContextBytes;

    public AutoDraftService(AutoDraftMapper autoDraftMapper, ModelGateway modelGateway, RuleDraftParser ruleParser,
                            PreviewAssembler previewAssembler, PreviewVendorBundler previewBundle,
                            ObjectMapper objectMapper,
                            AdminComponentService adminComponentService, AutoDraftProperties properties,
                            RepositoryWorktreeService repositoryWorktreeService, RepositoryService repositoryService,
                            @Value("${component-hub.ai.task-timeout:180s}") Duration taskTimeout,
                            @Value("${component-hub.ai.max-context-bytes:2097152}") int maxContextBytes) {
        this.autoDraftMapper = autoDraftMapper;
        this.modelGateway = modelGateway;
        this.ruleParser = ruleParser;
        this.previewAssembler = previewAssembler;
        this.previewBundle = previewBundle;
        this.objectMapper = objectMapper;
        this.adminComponentService = adminComponentService;
        this.properties = properties;
        this.repositoryWorktreeService = repositoryWorktreeService;
        this.repositoryService = repositoryService;
        this.taskTimeout = taskTimeout;
        this.maxContextBytes = maxContextBytes;
    }

    /**
     * description : 串行执行一次全部启用仓库的自动草稿扫描
     */
    public synchronized void run() {
        if (!properties.isEnabled()) return;
        for (RepositoryDtos.RepositoryItem repository : enabledRepositories()) {
            try {
                processRepository(repository);
            } catch (Exception exception) {
                log(repository.systemId(), null, "FAILED", 0, exception.getMessage());
            }
        }
    }

    /**
     * description : 扫描单个仓库并生成或更新草稿
     *
     * @param repository 仓库信息
     */
    private void processRepository(RepositoryDtos.RepositoryItem repository) throws Exception {
        Path workTree = repositoryWorktreeService.checkout(repository, repository.defaultBranch());
        String commit = repositoryWorktreeService.commitId(workTree);
        if (commit != null && commit.equals(lastSuccessCommit(repository.systemId()))) return;

        RepoFileReader.bind(workTree);
        List<String> errors = new ArrayList<>();
        int processed = 0;
        try {
            List<Entry> entries = discover(workTree);
            for (Entry entry : entries) {
                if (processed >= properties.getMaxComponents()) break;
                try {
                    GeneratedDraft generated = generateDraft(workTree, entry.path(), repository.pathAliases());
                    boolean saved = saveDraft(repository, generated.draft(), systemUser());
                    if (saved) processed++;
                } catch (Exception exception) {
                    errors.add(entry.path() + ": " + exception.getMessage());
                }
            }
            log(repository.systemId(), commit, errors.isEmpty() ? "SUCCESS" : "FAILED", processed,
                    errors.isEmpty() ? null : String.join(" | ", errors));
        } finally {
            RepoFileReader.unbind();
        }
    }

    /**
     * description : 查询启用的仓库配置
     *
     * @return 仓库列表
     */
    private List<RepositoryDtos.RepositoryItem> enabledRepositories() {
        return repositoryService.enabledRepositories();
    }

    /**
     * description : 优先使用模型工具发现组件入口
     *
     * @param workTree 工作目录
     * @return 入口列表
     */
    private List<Entry> discover(Path workTree) {
        try {
            String raw = AiTaskService.generateWithDeadline(modelGateway, "", "", resolveModel(), deadlineNanos());
            List<Entry> entries = parseEntries(raw);
            if (entries != null && !entries.isEmpty()) return entries;
        } catch (Exception ignored) {
            // 模型识别失败时回退到目录扫描
        }
        return fallbackDiscover(workTree);
    }

    /**
     * description : 解析模型返回的组件入口 JSON
     *
     * @param raw 原始响应
     * @return 入口列表
     */
    private List<Entry> parseEntries(String raw) throws com.fasterxml.jackson.core.JsonProcessingException {
        String text = raw == null ? "" : raw.trim();
        if (text.startsWith("```")) {
            text = text.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
        }
        JsonNode root = objectMapper.readTree(text);
        if (!root.isArray()) return List.of();
        List<Entry> entries = new ArrayList<>();
        for (JsonNode node : root) {
            String path = node.path("path").asText(null);
            if (path == null || path.isBlank()) continue;
            String name = node.path("name").asText(null);
            entries.add(new Entry(path.trim(), name == null ? null : name.trim()));
        }
        return entries;
    }

    /**
     * description : 模型发现失败时按文件规则扫描入口
     *
     * @param workTree 工作目录
     * @return 入口列表
     */
    private List<Entry> fallbackDiscover(Path workTree) {
        List<Entry> entries = new ArrayList<>();
        try (Stream<Path> stream = Files.walk(workTree, 12)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().equalsIgnoreCase("index.vue"))
                    .sorted(Comparator.comparingInt((Path path) -> path.getNameCount())
                            .thenComparing(path -> workTree.relativize(path).toString()))
                    .limit(properties.getMaxComponents())
                    .forEach(path -> {
                        String relative = workTree.relativize(path).toString().replace('\\', '/');
                        String name = path.getParent() == null ? null : path.getParent().getFileName().toString();
                        entries.add(new Entry(relative, name));
                    });
        } catch (IOException ignored) {
            // 目录不可读时返回空列表
        }
        return entries;
    }

    /**
     * description : 为单个仓库入口生成组件草稿
     *
     * @param workTree 工作目录
     * @param entryPath 入口路径
     * @param pathAliases 仓库配置的路径别名
     * @return 生成结果
     */
    private GeneratedDraft generateDraft(Path workTree, String entryPath, String pathAliases) throws Exception {
        Path entry = resolveUnder(workTree, entryPath);
        RepositoryImportGraph.Result resolution = RepositoryImportGraph.resolve(workTree, entry, maxContextBytes, pathAliases);
        String context = resolution.context();
        AiDtos.ComponentDraft draft = null;
        String mode = "MODEL";
        List<String> warnings = new ArrayList<>();
        Exception modelFailure = null;
        long deadline = deadlineNanos();
        for (int attempt = 0; attempt < 2 && draft == null; attempt++) {
            try {
                String raw = AiTaskService.generateWithDeadline(modelGateway, context, "", resolveModel(), deadline);
                draft = AiTaskService.normalizeDraft(AiTaskService.readDraft(raw, objectMapper), "BASE");
            } catch (Exception exception) {
                modelFailure = exception;
                if (attempt == 0 && System.nanoTime() < deadline) sleepQuietly(1000);
            }
        }
        if (draft == null) {
            mode = "RULE_FALLBACK";
            draft = ruleParser.parse(entryPath, "BASE", context);
            warnings.add("模型未配置或调用失败，当前结果由规则解析生成，请完整人工检查。");
            if (modelFailure != null && modelGateway.check().available()) {
                warnings.add("模型调用失败，已执行有限重试和密钥切换。");
            }
        }
        draft = AiTaskService.withPreview(draft, previewBundle.enrich(
                previewAssembler.assemble(entryPath, context, draft, false, resolution.aliases()),
                workTree, resolution.aliases()));
        if (draft.preview() != null) warnings.addAll(draft.preview().warnings());
        return new GeneratedDraft(draft, warnings, mode);
    }

    private boolean saveDraft(RepositoryDtos.RepositoryItem repository, AiDtos.ComponentDraft draft,
                              CurrentUser.UserIdentity user) {
        AdminComponentDtos.SaveRequest request = toSaveRequest(repository, draft);
        Long existing = findComponentId(draft.code());
        if (existing != null) {
            if (properties.getOverwrite() == AutoDraftProperties.OverwritePolicy.SKIP) return false;
            adminComponentService.update(existing, request, user);
            return true;
        }
        adminComponentService.create(request, user);
        return true;
    }

    /**
     * description : 将 AI 草稿转换为组件聚合保存请求
     *
     * @param repository 仓库信息
     * @param draft 草稿
     * @return 保存请求
     */
    private AdminComponentDtos.SaveRequest toSaveRequest(RepositoryDtos.RepositoryItem repository, AiDtos.ComponentDraft draft) {
        AdminComponentDtos.BasicInfo basicInfo = new AdminComponentDtos.BasicInfo(
                draft.name(), draft.code(), draft.componentType(), null, repository.systemId(), repository.departmentId(),
                "系统自动生成", null, draft.tags(), draft.summary(), draft.usageGuide(),
                draft.accessibilityGuide(), draft.compatibilityGuide());
        List<AdminComponentDtos.PropItem> props = draft.props().stream()
                .map(item -> new AdminComponentDtos.PropItem(null, item.name(), item.description(), item.dataType(),
                        item.defaultValue(), item.required(), item.optionalValues(), item.versionNo(), item.sortNo()))
                .toList();
        List<AdminComponentDtos.EventItem> events = draft.events().stream()
                .map(item -> new AdminComponentDtos.EventItem(null, item.name(), item.description(), item.callbackParams(),
                        item.triggerTiming(), item.returnType(), item.versionNo(), item.sortNo()))
                .toList();
        List<AdminComponentDtos.SlotItem> slots = draft.slots().stream()
                .map(item -> new AdminComponentDtos.SlotItem(null, item.name(), item.description(), item.slotProps(),
                        item.fallbackContent(), item.versionNo(), item.sortNo()))
                .toList();
        List<AdminComponentDtos.MethodItem> methods = draft.methods().stream()
                .map(item -> new AdminComponentDtos.MethodItem(null, item.name(), item.description(), item.methodParams(),
                        item.returnType(), item.asyncMethod(), item.versionNo(), item.sortNo()))
                .toList();
        List<AdminComponentDtos.CssVariableItem> cssVariables = draft.cssVariables().stream()
                .map(item -> new AdminComponentDtos.CssVariableItem(null, item.name(), item.description(),
                        item.defaultValue(), item.scopeName(), item.versionNo(), item.sortNo()))
                .toList();
        List<AdminComponentDtos.DependencyItem> dependencies = draft.dependencies().stream()
                .map(item -> new AdminComponentDtos.DependencyItem(null, item.packageName(), item.versionRange(),
                        item.dependencyType(), item.required(), item.description(), item.sortNo()))
                .toList();
        List<AdminComponentDtos.ExampleItem> examples = draft.examples().stream()
                .map(item -> new AdminComponentDtos.ExampleItem(null, item.title(), item.framework(), item.description(),
                        item.sourceCode(), item.sortNo()))
                .toList();
        return new AdminComponentDtos.SaveRequest(basicInfo, props, events, slots, methods, cssVariables,
                dependencies, examples, null, null, draft.preview());
    }

    /**
     * description : 按组件编码查询现有组件主键
     *
     * @param code 组件编码
     * @return 组件主键
     */
    private Long findComponentId(String code) {
        if (code == null || code.isBlank()) return null;
        return autoDraftMapper.findComponentId(code.trim());
    }

    /**
     * description : 查询系统最近成功提交号
     *
     * @param systemId 系统主键
     * @return 提交号
     */
    private String lastSuccessCommit(Long systemId) {
        return autoDraftMapper.findLastSuccessCommit(systemId);
    }

    /**
     * description : 保存自动草稿执行日志，主键显式使用 Sequence
     *
     * @param systemId 系统主键
     * @param commit 提交号
     * @param status 执行状态
     * @param count 生成数量
     * @param error 错误信息
     */
    private void log(Long systemId, String commit, String status, int count, String error) {
        autoDraftMapper.insertLog(systemId, commit, status, count, AiTaskService.truncate(error, 1900),
                properties.getSystemUserId());
    }

    /**
     * description : 在仓库根目录范围内解析安全相对路径
     *
     * @param workTree 工作目录
     * @param relative 相对路径
     * @return 安全路径
     */
    private Path resolveUnder(Path workTree, String relative) {
        Path resolved = workTree.resolve(relative.replace('\\', '/')).normalize();
        if (!resolved.startsWith(workTree)) {
            throw new BusinessException("AUTO_DRAFT_PATH", "组件入口路径越界: " + relative);
        }
        return resolved;
    }

    /**
     * description : 构造后台自动任务的系统管理员身份
     *
     * @return 用户身份
     */
    private CurrentUser.UserIdentity systemUser() {
        return new CurrentUser.UserIdentity(properties.getSystemUserId(), "system", "系统", null, List.of("ADMIN"));
    }

    /**
     * description : 解析自动草稿使用的启用模型
     *
     * @return 模型编码
     */
    private String resolveModel() {
        String selected = properties.getModel() == null || properties.getModel().isBlank()
                ? modelGateway.defaultModelName() : properties.getModel().trim();
        return modelGateway.models().stream().map(ModelGateway.ModelOption::code)
                .filter(selected::equals).findFirst().orElse(modelGateway.defaultModelName());
    }

    /**
     * description : 计算单次模型调用截止时间
     *
     * @return 纳秒截止值
     */
    private long deadlineNanos() {
        return System.nanoTime() + taskTimeout.toNanos();
    }

    /**
     * description : 响应中断的短暂退避等待
     *
     * @param millis 等待毫秒数
     */
    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * description : 自动扫描发现的组件入口
     */
    private record Entry(String path, String name) {
    }

    /**
     * description : 自动生成草稿及其警告和模式
     */
    private record GeneratedDraft(AiDtos.ComponentDraft draft, List<String> warnings, String mode) {
    }
}
