package com.company.componenthub.ai.application;

import com.company.componenthub.ai.dto.AiDtos;
import com.company.componenthub.ai.infrastructure.mapper.AutoDraftMapper;
import com.company.componenthub.ai.model.ModelGateway;
import com.company.componenthub.ai.tools.RepoFileReader;
import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.category.application.CategoryService;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.component.dto.AdminComponentDtos;
import com.company.componenthub.component.application.AdminComponentService;
import com.company.componenthub.repository.dto.RepositoryDtos;
import com.company.componenthub.repository.application.RepositoryService;
import com.company.componenthub.repository.application.RepositoryWorktreeService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 定时自动生成组件草稿：遍历启用仓库，先按文件规则扫描出组件候选并判定是否为组件文件，
 * 再由模型复核候选并给出组件英文名，逐个生成结构化草稿并按配置策略（跳过/覆盖）保存
 */
@Service
public class AutoDraftService {
    private static final Logger log = LoggerFactory.getLogger(AutoDraftService.class);

    /**
     * 目录扫描的最大深度，避免超深目录拖慢扫描
     */
    private static final int MAX_SCAN_DEPTH = 12;

    /**
     * 判定为非组件文件时最多记录的日志条数
     */
    private static final int MAX_SKIP_LOGS = 30;

    /**
     * 路径中的通用目录名，不作为组件名使用
     */
    private static final Set<String> GENERIC_PATH_SEGMENTS = Set.of("src", "components", "widgets", "blocks", "ui", "packages");

    private static final String CLASSIFY_SYSTEM_PROMPT = """
            你是企业前端组件库审查器。下面给出的是从组件仓库扫描出的候选 Vue 文件清单，
            请逐个判断它是否为可复用的组件，并给出组件英文名。
            判断标准：
            - src/components、packages/*/src/components 等组件目录下的常规单文件组件是组件；
            - 页面（views/pages）、布局（layouts）、应用入口、示例、测试、纯工具或样式文件不是组件；
            - name 必须是 PascalCase 英文名、以字母开头、能反映组件用途，如 UserTable。
            只返回一个 JSON 数组，不要 Markdown 代码块，不要调用任何工具，不要输出其他内容。每个元素格式：
            [{"path": "src/components/UserTable/index.vue", "name": "UserTable", "component": true, "reason": "用户表格组件"}]
            path 必须与清单中的相对路径完全一致；判定为非组件时 component 为 false 并给出 reason。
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
     * 分类服务：提供可选分类名称并解析 AI 给出的分类
     */
    private final CategoryService categoryService;

    /**
     * 任务超时时间
     */
    private final Duration taskTimeout;

    /**
     * 上下文大小上限（字节）
     */
    private final int maxContextBytes;

    /**
     * 手动触发扫描使用的执行器
     */
    private final Executor executor;

    /**
     * 扫描运行状态，保证同一时间只有一个扫描在执行
     */
    private final AtomicBoolean running = new AtomicBoolean(false);

    public AutoDraftService(AutoDraftMapper autoDraftMapper, ModelGateway modelGateway, RuleDraftParser ruleParser,
                            PreviewAssembler previewAssembler, PreviewVendorBundler previewBundle,
                            ObjectMapper objectMapper,
                            AdminComponentService adminComponentService, AutoDraftProperties properties,
                            RepositoryWorktreeService repositoryWorktreeService, RepositoryService repositoryService,
                            CategoryService categoryService,
                            @Qualifier("aiTaskExecutor") Executor executor,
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
        this.categoryService = categoryService;
        this.executor = executor;
        this.taskTimeout = taskTimeout;
        this.maxContextBytes = maxContextBytes;
    }

    /**
     * description : 执行一次全部启用仓库的自动草稿扫描（增量：提交号未变化的仓库直接跳过）
     */
    public void run() {
        if (!running.compareAndSet(false, true)) {
            log.warn("已有自动草稿扫描在执行，本次跳过");
            return;
        }
        try {
            execute(false);
        } finally {
            running.set(false);
        }
    }

    /**
     * description : 异步强制重扫一次，忽略提交号增量判断，供管理端手动执行使用
     * 人点了按钮就应该看到结果，因此手动触发不做增量跳过；同名组件仍按 overwrite 策略处理
     *
     * @return 是否成功开始，已有扫描在执行时返回 false
     */
    public boolean trigger() {
        if (!running.compareAndSet(false, true)) return false;
        executor.execute(() -> {
            try {
                execute(true);
            } catch (Exception exception) {
                log.warn("手动触发的自动草稿扫描失败：{}", exception.getMessage());
            } finally {
                running.set(false);
            }
        });
        return true;
    }

    /**
     * description : 查询当前是否有扫描在执行
     *
     * @return 是否在执行
     */
    public boolean isRunning() {
        return running.get();
    }

    /**
     * description : 返回自动扫描实际使用的模型编码
     *
     * @return 模型编码
     */
    public String modelName() {
        return resolveModel();
    }

    /**
     * description : 遍历启用仓库并逐个生成草稿
     *
     * @param force 是否忽略提交号增量判断
     */
    private void execute(boolean force) {
        for (RepositoryDtos.RepositoryItem repository : enabledRepositories()) {
            try {
                processRepository(repository, force);
            } catch (Exception exception) {
                saveLog(repository.systemId(), null, "FAILED", 0, 0, exception.getMessage());
            }
        }
    }

    /**
     * description : 扫描单个仓库并生成或更新草稿
     *
     * @param repository 仓库信息
     */
    /**
     * description : 扫描单个仓库并生成或更新草稿
     *
     * @param repository 仓库信息
     * @param force 是否忽略提交号增量判断
     */
    private void processRepository(RepositoryDtos.RepositoryItem repository, boolean force) throws Exception {
        Path workTree = repositoryWorktreeService.checkout(repository, repository.defaultBranch());
        String commit = repositoryWorktreeService.commitId(workTree);
        if (!force && commit != null && commit.equals(lastSuccessCommit(repository.systemId()))) {
            log.info("仓库自上次成功扫描后没有新提交，按增量跳过：system={}，commit={}", repository.systemId(), commit);
            return;
        }

        RepoFileReader.bind(workTree);
        List<String> errors = new ArrayList<>();
        int processed = 0;
        int existing = 0;
        try {
            Discovery discovery = discover(workTree);
            List<Entry> entries = discovery.entries();
            int limit = properties.getMaxComponents();
            if (entries.size() > limit) {
                log.info("仓库组件入口共 {} 个，按上限处理前 {} 个：system={}", entries.size(), limit, repository.systemId());
            }
            int attempted = 0;
            List<String> notes = new ArrayList<>();
            for (Entry entry : entries) {
                if (processed >= limit || attempted >= limit) break;
                attempted++;
                // 同名组件已存在且策略为跳过时，不必再花一次模型调用去生成注定被丢弃的草稿
                if (properties.getOverwrite() == AutoDraftProperties.OverwritePolicy.SKIP
                        && entry.name() != null && !entry.name().isBlank() && findComponentId(entry.name()) != null) {
                    existing++;
                    continue;
                }
                try {
                    GeneratedDraft generated = generateDraft(workTree, entry, repository.pathAliases(), repository.departmentId());
                    SaveOutcome outcome = saveDraft(repository, generated.draft(), systemUser());
                    if (outcome.saved()) {
                        processed++;
                    } else {
                        existing++;
                        if (outcome.note() != null) notes.add(entry.path() + ": " + outcome.note());
                    }
                } catch (Exception exception) {
                    errors.add(entry.path() + ": " + exception.getMessage());
                }
            }
            if (discovery.skipped() > 0) {
                log.info("仓库扫描跳过 {} 个非组件文件：system={}，前若干条：{}",
                        discovery.skipped(), repository.systemId(), String.join("；", discovery.skippedReasons()));
            }
            log.info("仓库扫描完成：system={}，候选组件 {} 个，生成草稿 {} 个，同名已存在跳过 {} 个，非组件跳过 {} 个，force={}",
                    repository.systemId(), entries.size(), processed, existing, discovery.skipped(), force);
            // 说明与失败原因共用一个字段：状态仍以是否出现真正的失败为准
            List<String> messages = new ArrayList<>(errors);
            messages.addAll(notes);
            saveLog(repository.systemId(), commit, errors.isEmpty() ? "SUCCESS" : "FAILED", processed,
                    discovery.skipped(), messages.isEmpty() ? null : String.join(" | ", messages));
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
     * description : 识别仓库中的组件入口
     * 先按文件规则扫描出候选组件，再让模型复核并给出组件英文名；
     * 仓库里的页面、示例、测试文件在规则阶段就被挡掉，不会进入解析
     *
     * @param workTree 工作目录
     * @return 入口列表与跳过统计
     */
    private Discovery discover(Path workTree) {
        Discovery candidates = scanComponents(workTree);
        if (candidates.entries().isEmpty()) return candidates;
        return classify(candidates);
    }

    /**
     * description : 让模型复核规则扫描出的候选文件并给出组件英文名
     * 纯文本分类任务，不需要工具调用；模型不可用或结果不合法时保留规则判定结果
     * 位于 components 等组件目录下的候选即使被模型否定也保留，目录约定比模型判断更可靠
     *
     * @param candidates 规则扫描结果
     * @return 复核后的入口列表与跳过统计
     */
    private Discovery classify(Discovery candidates) {
        String raw;
        try {
            raw = AiTaskService.generateWithDeadline(modelGateway, CLASSIFY_SYSTEM_PROMPT, candidateList(candidates.entries()),
                    "请逐个判断下列候选文件是否为可复用的 Vue 组件，并给出 PascalCase 英文名", resolveModel(), deadlineNanos());
        } catch (Exception exception) {
            log.warn("模型复核组件候选失败，保留目录扫描结果：{}", exception.getMessage());
            return candidates;
        }
        Map<String, Verdict> verdicts = parseVerdicts(raw);
        if (verdicts.isEmpty()) {
            log.warn("模型复核结果不是可用的 JSON 数组，保留目录扫描结果");
            return candidates;
        }
        List<Entry> entries = new ArrayList<>();
        List<String> skippedReasons = new ArrayList<>(candidates.skippedReasons());
        int skipped = candidates.skipped();
        int dropped = 0;
        int renamed = 0;
        for (Entry entry : candidates.entries()) {
            Verdict verdict = verdicts.get(entry.path());
            if (verdict == null) {
                entries.add(entry);
                continue;
            }
            if (!verdict.component() && !ComponentFileDetector.inComponentDirectory(entry.path())) {
                dropped++;
                skipped++;
                if (skippedReasons.size() < MAX_SKIP_LOGS) {
                    skippedReasons.add(entry.path() + "（模型判定为非组件：" + verdict.reason() + "）");
                }
                continue;
            }
            String name = normalizeComponentName(verdict.name());
            if (name != null && !name.equals(entry.name())) renamed++;
            entries.add(new Entry(entry.path(), name == null ? entry.name() : name));
        }
        log.info("模型复核组件候选：候选 {} 个，判定为非组件 {} 个，重命名 {} 个",
                candidates.entries().size(), dropped, renamed);
        return new Discovery(entries, skipped, skippedReasons);
    }

    /**
     * description : 构造提交给模型的候选文件清单
     *
     * @param entries 候选文件
     * @return 清单文本
     */
    private static String candidateList(List<Entry> entries) {
        StringBuilder builder = new StringBuilder("共 ").append(entries.size()).append(" 个候选文件：\n");
        for (Entry entry : entries) {
            builder.append("- ").append(entry.path()).append('\n');
        }
        return builder.toString();
    }

    /**
     * description : 解析模型复核结果
     *
     * @param raw 原始响应
     * @return 以仓库相对路径为键的判定结果
     */
    private Map<String, Verdict> parseVerdicts(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.startsWith("```")) {
            text = text.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
        }
        Map<String, Verdict> verdicts = new LinkedHashMap<>();
        try {
            JsonNode root = objectMapper.readTree(text);
            if (!root.isArray()) return Map.of();
            for (JsonNode node : root) {
                String path = node.path("path").asText(null);
                if (path == null || path.isBlank()) continue;
                String name = node.path("name").asText(null);
                String reason = node.path("reason").asText(null);
                verdicts.put(path.trim().replace('\\', '/'),
                        new Verdict(name == null ? null : name.trim(), readComponentFlag(node.get("component")),
                                reason == null ? "未说明" : reason.trim()));
            }
        } catch (Exception exception) {
            log.warn("解析模型复核结果失败：{}", exception.getMessage());
            return Map.of();
        }
        return verdicts;
    }

    /**
     * description : 读取模型返回的 component 标记，缺失或类型异常时按组件处理
     *
     * @param node 字段节点
     * @return 是否为组件
     */
    private static boolean readComponentFlag(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) return true;
        if (node.isBoolean()) return node.booleanValue();
        if (node.isTextual()) return !"false".equalsIgnoreCase(node.asText().trim());
        return true;
    }

    /**
     * description : 规范化模型给出的组件英文名，非法时返回 null 由调用方沿用路径推断的名字
     *
     * @param raw 原始名称
     * @return PascalCase 组件名
     */
    private static String normalizeComponentName(String raw) {
        String cleaned = String.valueOf(raw == null ? "" : raw).replaceAll("[^A-Za-z0-9]+", " ").trim();
        if (cleaned.isEmpty()) return null;
        StringBuilder builder = new StringBuilder();
        for (String part : cleaned.split("\\s+")) {
            if (part.isEmpty()) continue;
            builder.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        String value = builder.toString();
        if (value.isEmpty()) return null;
        // 组件编码必须以字母开头，与组件录入校验保持一致
        if (!Character.isLetter(value.charAt(0))) value = "C" + value;
        return value.length() > 60 ? value.substring(0, 60) : value;
    }

    /**
     * description : 按文件规则扫描仓库中的组件文件
     *
     * @param workTree 工作目录
     * @return 入口列表与跳过统计
     */
    private Discovery scanComponents(Path workTree) {
        List<Entry> entries = new ArrayList<>();
        List<String> skippedReasons = new ArrayList<>();
        int[] skipped = new int[1];
        int limit = properties.getMaxScanResults();
        int maxDepth = workTree.getNameCount() + MAX_SCAN_DEPTH;
        try {
            Files.walkFileTree(workTree, Set.of(), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attributes) {
                    if (dir.equals(workTree)) return FileVisitResult.CONTINUE;
                    if (dir.getNameCount() > maxDepth) return FileVisitResult.SKIP_SUBTREE;
                    return ComponentFileDetector.isPrunedDirectory(dir.getFileName().toString())
                            ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    if (entries.size() >= limit) return FileVisitResult.TERMINATE;
                    String relative = workTree.relativize(file).toString().replace('\\', '/');
                    if (!relative.toLowerCase(Locale.ROOT).endsWith(".vue")) return FileVisitResult.CONTINUE;
                    // 路径上就不像组件的文件不必读内容，但仍然计入跳过数量，便于维护者核对扫描范围
                    String content = ComponentFileDetector.isScannablePath(relative) ? readContent(workTree, relative) : null;
                    ComponentFileDetector.Decision decision = ComponentFileDetector.inspect(relative, content);
                    if (decision.component()) {
                        entries.add(new Entry(relative, componentName(relative)));
                    } else {
                        skipped[0]++;
                        if (skippedReasons.size() < MAX_SKIP_LOGS) {
                            skippedReasons.add(relative + "（" + decision.reason() + "）");
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exception) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException exception) {
            log.warn("遍历仓库目录失败：{}", exception.getMessage());
        }
        // 先浅后深，保证稳定顺序与可预期的处理优先级
        entries.sort(Comparator.comparingInt((Entry entry) -> entry.path().split("/").length).thenComparing(Entry::path));
        if (entries.size() >= limit) {
            log.warn("候选组件入口达到扫描上限 {}，其余文件已忽略，可调大 max-scan-results", limit);
        }
        return new Discovery(entries, skipped[0], skippedReasons);
    }

    /**
     * description : 读取仓库内文件内容，路径越界、文件过大或读取失败时返回 null
     *
     * @param workTree 工作目录
     * @param relative 仓库相对路径
     * @return 文件内容
     */
    private String readContent(Path workTree, String relative) {
        try {
            Path file = resolveUnder(workTree, relative);
            if (!Files.isRegularFile(file) || Files.size(file) > ComponentFileDetector.MAX_READ_BYTES) return null;
            return Files.readString(file, java.nio.charset.StandardCharsets.UTF_8).replace("\u0000", "");
        } catch (Exception exception) {
            return null;
        }
    }

    /**
     * description : 按入口路径推断组件英文名，优先取组件目录名
     *
     * @param relative 仓库相对路径
     * @return 组件名
     */
    private static String componentName(String relative) {
        String[] segments = String.valueOf(relative == null ? "" : relative).split("/");
        if (segments.length == 0) return "Component";
        String fileName = segments[segments.length - 1];
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        if (!base.isBlank() && !"index".equalsIgnoreCase(base)) return base;
        // index.vue 这类入口用组件目录名，避免所有组件都叫 index
        for (int index = segments.length - 2; index >= 0; index--) {
            String segment = segments[index];
            if (segment.isBlank() || GENERIC_PATH_SEGMENTS.contains(segment.toLowerCase(Locale.ROOT))) continue;
            return segment;
        }
        return base.isBlank() ? "Component" : base;
    }

    /**
     * description : 为单个仓库入口生成组件草稿
     *
     * @param workTree 工作目录
     * @param entry 组件入口
     * @param pathAliases 仓库配置的路径别名
     * @param departmentId 仓库所属部门，用于限定可选分类
     * @return 生成结果
     */
    private GeneratedDraft generateDraft(Path workTree, Entry entry, String pathAliases, Long departmentId) throws Exception {
        String entryPath = entry.path();
        Path entryFile = resolveUnder(workTree, entryPath);
        RepositoryImportGraph.Result resolution = RepositoryImportGraph.resolve(workTree, entryFile, maxContextBytes, pathAliases);
        String context = resolution.context();
        List<String> categoryOptions = categoryService.optionNames("BASE", departmentId);
        // 上下文里会包含被依赖的其它组件，必须点明本次要解析的是哪个入口，否则模型可能套用别的组件名
        StringBuilder guidance = new StringBuilder("本次解析的组件入口是 ").append(entryPath)
                .append("，name 与 code 必须对应这个入口本身的组件，不要使用上下文里其它组件的名字。");
        if (!categoryOptions.isEmpty()) {
            guidance.append("\n可选组件分类（categoryName 必须从中原样选择一个）：").append(String.join("、", categoryOptions));
        }
        AiDtos.ComponentDraft draft = null;
        String mode = "MODEL";
        List<String> warnings = new ArrayList<>();
        Exception modelFailure = null;
        long deadline = deadlineNanos();
        for (int attempt = 0; attempt < 2 && draft == null; attempt++) {
            try {
                String raw = AiTaskService.generateWithDeadline(modelGateway, context, guidance.toString(), resolveModel(), deadline);
                draft = AiTaskService.normalizeDraft(AiTaskService.readDraft(raw, objectMapper), "BASE");
            } catch (Exception exception) {
                modelFailure = exception;
                if (attempt == 0 && System.nanoTime() < deadline) sleepQuietly(1000);
            }
        }
        if (draft == null) {
            mode = "RULE_FALLBACK";
            // 规则解析按来源文件名生成组件编码，优先用模型复核出的组件名，避免所有组件都叫 Component
            String ruleName = entry.name() == null || entry.name().isBlank() ? componentName(entryPath) : entry.name();
            draft = ruleParser.parse(ruleName + ".vue", "BASE", context);
            warnings.add("模型未配置或调用失败，当前结果由规则解析生成，请完整人工检查。");
            if (modelFailure != null && modelGateway.check().available()) {
                warnings.add("模型调用失败，已执行有限重试和密钥切换。");
            }
        }
        // 自动扫描的组件编码以仓库目录名为准：模型偶尔会把某个入口命名成另一个组件的编码，
        // 在 OVERWRITE 策略下会把内容写进别的组件，这里直接纠正
        String entryCode = normalizeComponentName(entry.name() == null || entry.name().isBlank()
                ? componentName(entryPath) : entry.name());
        if (entryCode != null && !entryCode.equalsIgnoreCase(draft.code())) {
            log.warn("模型给出的组件编码与仓库目录不一致，按目录名纠正：entry={}，模型={}，纠正为={}",
                    entryPath, draft.code(), entryCode);
            draft = draft.withCode(entryCode);
        }
        draft = AiTaskService.withPreview(draft, previewBundle.enrich(
                previewAssembler.assemble(entryPath, context, draft, false, resolution.aliases()),
                workTree, resolution.aliases()));
        if (draft.preview() != null) warnings.addAll(draft.preview().warnings());
        return new GeneratedDraft(draft, warnings, mode);
    }

    /**
     * description : 保存单个组件草稿
     * 编码被逻辑删除的同名组件占用时不能当成扫描失败：这类冲突只记说明，其余组件照常生成
     *
     * @param repository 仓库信息
     * @param draft 组件草稿
     * @param user 操作用户
     * @return 保存结果
     */
    private SaveOutcome saveDraft(RepositoryDtos.RepositoryItem repository, AiDtos.ComponentDraft draft,
                                  CurrentUser.UserIdentity user) {
        AdminComponentDtos.SaveRequest request = toSaveRequest(repository, draft);
        Long existing = findComponentId(draft.code());
        if (existing != null) {
            if (properties.getOverwrite() == AutoDraftProperties.OverwritePolicy.SKIP) return SaveOutcome.skipped();
            // 覆盖已有组件时版本号在库里已有版本基础上 +1，而不是沿用模型或默认值
            request = withVersion(request, nextVersion(autoDraftMapper.findVersionByCode(draft.code())));
            adminComponentService.update(existing, request, user);
            return SaveOutcome.ok();
        }
        try {
            adminComponentService.create(request, user);
            return SaveOutcome.ok();
        } catch (BusinessException exception) {
            if (!"COMPONENT_409".equals(exception.code())) throw exception;
            // 组件编码在库里已经存在但不可见：同名组件被逻辑删除后仍占用编码
            return SaveOutcome.blocked("组件编码已被占用（同名组件被删除后仍占用编码，需要单独处理）");
        }
    }

    /**
     * description : 计算下一个版本号：在库里已有版本的最后一段数字上加 1
     * 例如 v1.0.0 → v1.0.1、1.0 → 1.1；无法解析时按 v0.1.0 递进
     *
     * @param current 当前版本号
     * @return 下一个版本号
     */
    private static String nextVersion(String current) {
        String value = String.valueOf(current == null ? "" : current).trim();
        if (value.isEmpty()) return "v0.1.1";
        Matcher matcher = Pattern.compile("^(.*?)(\\d+)$").matcher(value);
        if (!matcher.find()) return value + ".1";
        String prefix = matcher.group(1);
        String digits = matcher.group(2);
        try {
            long next = Long.parseLong(digits) + 1;
            return prefix + String.format("%0" + digits.length() + "d", next);
        } catch (NumberFormatException exception) {
            return value + ".1";
        }
    }

    /**
     * description : 复制保存请求并替换版本号
     *
     * @param request 原请求
     * @param versionNo 新版本号
     * @return 新请求
     */
    private static AdminComponentDtos.SaveRequest withVersion(AdminComponentDtos.SaveRequest request, String versionNo) {
        AdminComponentDtos.BasicInfo info = request.basicInfo();
        AdminComponentDtos.BasicInfo updated = new AdminComponentDtos.BasicInfo(info.name(), info.code(),
                info.componentType(), info.categoryId(), info.systemId(), info.departmentId(), info.maintainerName(),
                versionNo, info.tags(), info.summary(), info.usageGuide(), info.accessibilityGuide(),
                info.compatibilityGuide());
        return new AdminComponentDtos.SaveRequest(updated, request.props(), request.events(), request.slots(),
                request.methods(), request.cssVariables(), request.dependencies(), request.examples(),
                request.imageIds(), request.versionLock(), request.preview());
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
                draft.name(), draft.code(), draft.componentType(),
                categoryService.resolveId(repository.departmentId(), "BASE", draft.categoryName()),
                repository.systemId(), repository.departmentId(),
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
     * @param skipped 被判定为非组件文件而跳过的数量
     * @param error 错误信息
     */
    private void saveLog(Long systemId, String commit, String status, int count, int skipped, String error) {
        autoDraftMapper.insertLog(systemId, commit, status, count, skipped, AiTaskService.truncate(error, 1900),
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
     * description : 草稿保存结果
     *
     * @param saved 是否已保存
     * @param note 未保存时的说明，非失败原因
     */
    private record SaveOutcome(boolean saved, String note) {
        /**
         * description : 保存成功
         *
         * @return 结果
         */
        static SaveOutcome ok() {
            return new SaveOutcome(true, null);
        }

        /**
         * description : 按覆盖策略跳过
         *
         * @return 结果
         */
        static SaveOutcome skipped() {
            return new SaveOutcome(false, null);
        }

        /**
         * description : 被占用而无法保存
         *
         * @param note 说明
         * @return 结果
         */
        static SaveOutcome blocked(String note) {
            return new SaveOutcome(false, note);
        }
    }

    /**
     * description : 组件入口发现结果
     *
     * @param entries 判定为组件的入口
     * @param skipped 被判定为非组件文件而跳过的数量
     * @param skippedReasons 跳过原因摘要，仅用于应用日志
     */
    private record Discovery(List<Entry> entries, int skipped, List<String> skippedReasons) {
    }

    /**
     * description : 模型对候选文件的复核结论
     *
     * @param name 组件英文名，可能为空
     * @param component 是否为组件
     * @param reason 判定说明
     */
    private record Verdict(String name, boolean component, String reason) {
    }

    /**
     * description : 自动扫描发现的组件入口
     *
     * @param path 仓库相对路径
     * @param name 组件英文名
     */
    private record Entry(String path, String name) {
    }

    /**
     * description : 自动生成草稿及其警告和模式
     */
    private record GeneratedDraft(AiDtos.ComponentDraft draft, List<String> warnings, String mode) {
    }
}
