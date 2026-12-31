package com.company.componenthub.ai.application;

import com.company.componenthub.ai.dto.AiDtos;
import com.company.componenthub.ai.application.ComponentDiscovery.Discovery;
import com.company.componenthub.ai.application.ComponentDiscovery.Entry;
import static com.company.componenthub.ai.application.ComponentDiscovery.componentName;
import static com.company.componenthub.ai.application.ComponentDiscovery.normalizeComponentName;
import static com.company.componenthub.ai.application.ComponentDiscovery.resolveUnder;
import com.company.componenthub.ai.infrastructure.mapper.AutoDraftMapper;
import com.company.componenthub.ai.infrastructure.mapper.AutoDraftSettingMapper;
import com.company.componenthub.ai.application.AutoDraftProperties.OverwritePolicy;
import com.company.componenthub.ai.model.ModelGateway;
import com.company.componenthub.ai.tools.RepoFileReader;
import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.category.application.CategoryService;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.component.dto.AdminComponentDtos;
import com.company.componenthub.component.application.AdminComponentService;
import com.company.componenthub.component.application.ComponentDependencyType;
import com.company.componenthub.repository.dto.RepositoryDtos;
import com.company.componenthub.repository.application.RepositoryService;
import com.company.componenthub.repository.application.RepositoryWorktreeService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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
     * 自动草稿数据访问
     */
    private final AutoDraftMapper autoDraftMapper;
    private final AutoDraftSettingMapper settingMapper;

    /**
     * 模型网关
     */
    private final ModelGateway modelGateway;

    /**
     * 共享草稿生成流程
     */
    private final AiDraftGenerator draftGenerator;
    private final ComponentDiscovery componentDiscovery;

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

    /** 组合仓库发现、共享生成策略、预览和保存依赖，服务本身只维护扫描调度状态。 */
    public AutoDraftService(AutoDraftMapper autoDraftMapper, AutoDraftSettingMapper settingMapper, ModelGateway modelGateway, AiDraftGenerator draftGenerator, ComponentDiscovery componentDiscovery,
                            PreviewAssembler previewAssembler, PreviewVendorBundler previewBundle,
                            ObjectMapper objectMapper,
                            AdminComponentService adminComponentService, AutoDraftProperties properties,
                            RepositoryWorktreeService repositoryWorktreeService, RepositoryService repositoryService,
                            CategoryService categoryService,
                            @Qualifier("aiTaskExecutor") Executor executor,
                            @Value("${component-hub.ai.task-timeout:180s}") Duration taskTimeout,
                            @Value("${component-hub.ai.max-context-bytes:2097152}") int maxContextBytes) {
        this.autoDraftMapper = autoDraftMapper;
        this.settingMapper = settingMapper;
        this.modelGateway = modelGateway;
        this.draftGenerator = draftGenerator;
        this.componentDiscovery = componentDiscovery;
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
     * 执行一次全部启用仓库的自动草稿扫描（增量：提交号未变化的仓库直接跳过）
     */
    public void run() {
        if (!running.compareAndSet(false, true)) {
            log.warn("已有自动草稿扫描在执行，本次跳过");
            return;
        }
        try {
            execute(false, overwritePolicy());
        } finally {
            running.set(false);
        }
    }

    /**
     * 异步强制重扫一次，忽略提交号增量判断，供管理端手动执行使用
     * 人点了按钮就应该看到结果，因此手动触发不做增量跳过；同名组件仍按 overwrite 策略处理
     *
     * @return 是否成功开始，已有扫描在执行时返回 false
     */
    public boolean trigger() {
        if (!running.compareAndSet(false, true)) return false;
        try {
            OverwritePolicy policy = overwritePolicy();
            executor.execute(() -> {
                try {
                    execute(true, policy);
                } catch (Exception exception) {
                    log.error("手动扫描启动失败", exception);
                } finally {
                    running.set(false);
                }
            });
            return true;
        } catch (RuntimeException exception) {
            running.set(false);
            throw exception;
        }
    }

    /** 数据库未设置时沿用部署配置。每轮只取一次，防止不同仓库应用不同的策略。 */
    public OverwritePolicy overwritePolicy() {
        String stored = settingMapper.findOverwrite();
        return stored == null ? properties.getOverwrite() : OverwritePolicy.valueOf(stored);
    }

    /**
     * 查询当前是否有扫描在执行
     *
     * @return 是否在执行
     */
    public boolean isRunning() {
        return running.get();
    }

    /**
     * 返回自动扫描实际使用的模型编码
     *
     * @return 模型编码
     */
    public String modelName() {
        return resolveModel();
    }

    /**
     * 遍历启用仓库并逐个生成草稿
     *
     * @param force 是否忽略提交号增量判断
     */
    private void execute(boolean force, OverwritePolicy policy) {
        for (RepositoryDtos.RepositoryItem repository : enabledRepositories()) {
            try {
                log.info("开始扫描仓库，system={}，force={}，overwrite={}", repository.systemId(), force, policy);
                processRepository(repository, force, policy);
            } catch (Exception exception) {
                if (exception instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                    log.info("停止扫描，任务已中断，system={}", repository.systemId());
                    return;
                }
                if (exception instanceof BusinessException business) {
                    log.warn("仓库自动扫描失败，system={}，code={}，原因={}", repository.systemId(), business.code(), business.getMessage());
                } else {
                    log.warn("仓库自动扫描失败，system={}，异常类型={}", repository.systemId(), exception.getClass().getSimpleName());
                }
                saveLog(repository.systemId(), null, "FAILED", 0, 0, exception.getMessage());
            }
        }
    }

    /**
     * 扫描单个仓库并生成或更新草稿
     *
     * @param repository 仓库信息
     * @param force 是否忽略提交号增量判断
     */
    private void processRepository(RepositoryDtos.RepositoryItem repository, boolean force, OverwritePolicy policy) throws Exception {
        Path workTree = repositoryWorktreeService.checkout(repository, repository.defaultBranch());
        String commit = repositoryWorktreeService.commitId(workTree);
        if (!force && commit != null && commit.equals(lastSuccessCommit(repository.systemId()))) {
            saveLog(repository.systemId(), commit, "SKIPPED", 0, 0, "与上次成功扫描的提交号相同，无新提交");
            log.info("仓库自上次成功扫描后没有新提交，按增量跳过：system={}，commit={}", repository.systemId(), commit);
            return;
        }

        List<String> errors = new ArrayList<>();
        int processed = 0;
        int existing = 0;
        try (var scan = new ScanContext(workTree, repository)) {
            Discovery discovery = componentDiscovery.discover(workTree, resolveModel(), taskTimeout);
            List<Entry> entries = discovery.entries();
            int limit = properties.getMaxComponents();
            if (entries.size() > limit) {
                log.info("仓库组件入口共 {} 个，最多尝试生成 {} 个：system={}", entries.size(), limit, repository.systemId());
            }
            int attempted = 0;
            List<String> notes = new ArrayList<>();
            var origins = new java.util.HashMap<String, String>();
            for (Entry entry : entries) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException("扫描被中断");
                if (attempted >= limit) {
                    notes.add("已达到单次生成上限 " + limit + "，其余入口尚未处理");
                    break;
                }
                try {
                    // 已有且不能覆盖的组件不消耗模型调用和单仓库生成额度。
                    String code = normalizeComponentName(entryName(entry));
                    if (code != null) {
                        String previous = origins.putIfAbsent(code.toLowerCase(java.util.Locale.ROOT), entry.path());
                        if (previous != null) {
                            notes.add("组件编码重复 " + code + "，保留 " + previous + "，跳过 " + entry.path());
                            continue;
                        }
                    }
                    Long id = findComponentId(code);
                    if (id != null && (policy == OverwritePolicy.SKIP
                            || autoDraftMapper.findWritableDraft(id, repository.systemId(), properties.getSystemUserId()) == null)) {
                        existing++;
                        continue;
                    }
                    attempted++;
                    scan.prepare();
                    GeneratedDraft generated = generateDraft(scan, entry);
                    SaveOutcome outcome = saveDraft(repository, generated.draft(), systemUser(), policy);
                    if (outcome.saved()) {
                        processed++;
                    } else {
                        existing++;
                        if (outcome.note() != null) notes.add(entry.path() + ": " + outcome.note());
                    }
                } catch (InterruptedException interrupted) {
                    throw interrupted;
                } catch (Exception exception) {
                    log.warn("自动扫描组件失败，system={}，commit={}，path={}，code={}", repository.systemId(), commit,
                            entry.path(), exception instanceof BusinessException business ? business.code() : exception.getClass().getSimpleName());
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
            if (existing > 0) messages.add("跳过已有组件 " + existing + " 个，"
                    + (policy == OverwritePolicy.SKIP ? "未开启覆盖" : "保留已发布、人工维护或其他系统的同编码组件"));
            messages.addAll(notes);
            saveLog(repository.systemId(), commit, errors.isEmpty() ? "SUCCESS" : "FAILED", processed,
                    discovery.skipped(), messages.isEmpty() ? null : String.join(" | ", messages));
        } finally {
            RepoFileReader.unbind();
        }
    }

    /**
     * 查询启用的仓库配置
     *
     * @return 仓库列表
     */
    private List<RepositoryDtos.RepositoryItem> enabledRepositories() {
        return repositoryService.enabledRepositories();
    }

    /** 预查和保存都使用发现阶段确定的入口名，缺失时回退到路径推导的名称。 */
    private static String entryName(Entry entry) {
        return entry.name() == null || entry.name().isBlank() ? componentName(entry.path()) : entry.name();
    }

    /** 每个仓库独占一次扫描上下文。全部跳过时不复制仓库、不读取分类。 */
    private final class ScanContext implements AutoCloseable {
        private Path source;
        private final RepositoryDtos.RepositoryItem repository;
        private PreviewRuntimeWorkspace workspace;
        private java.util.Map<String, String> aliases;
        private List<String> categories;
        private String snapshotError;

        ScanContext(Path source, RepositoryDtos.RepositoryItem repository) {
            this.source = source;
            this.repository = repository;
        }

        void prepare() {
            if (aliases != null) return;
            categories = categoryService.optionNames("BASE", repository.departmentId());
            if (workspace == null && snapshotError == null) {
                try {
                    workspace = previewBundle.captureForScan(source);
                    if (workspace != null) source = workspace.snapshot();
                } catch (java.io.IOException | RuntimeException failure) {
                    snapshotError = "预览快照失败，已保留文档：" + PreviewBuildDiagnostics.redact(failure.getMessage());
                    log.warn("system={}，{}", repository.systemId(), snapshotError);
                }
            }
            RepoFileReader.bind(source);
            aliases = RepositoryImportGraph.aliases(source, repository.pathAliases());
        }

        AiDtos.ComponentDraft preview(AiDtos.ComponentDraft draft, String path, RepositoryImportGraph.Result resolution) {
            var preview = previewAssembler.assemble(path, resolution.context(), draft, false, resolution.aliases());
            if (snapshotError != null && preview != null) {
                var notes = new ArrayList<>(preview.warnings());
                notes.add(snapshotError);
                preview = new com.company.componenthub.component.dto.CatalogDtos.ComponentPreview(
                        preview.entryFile(), preview.files(), preview.defaultSlot(), notes);
            } else if (workspace != null) {
                preview = previewBundle.enrichScan(preview, workspace, aliases);
            } else {
                preview = previewBundle.enrich(preview, source, aliases);
            }
            return AiDraftCodec.withPreview(draft, preview);
        }

        @Override public void close() {
            if (workspace != null) workspace.close();
        }
    }

    /** 文档提取、模型读取和预览构建共用同一份源码。 */
    private GeneratedDraft generateDraft(ScanContext scan, Entry entry) throws Exception {
        String entryPath = entry.path();
        Path entryFile = resolveUnder(scan.source, entryPath);
        var resolution = RepositoryImportGraph.resolveWithAliases(scan.source, entryFile, maxContextBytes, scan.aliases);
        String context = resolution.context();
        List<String> categoryOptions = scan.categories;
        // 上下文里会包含被依赖的其它组件，必须点明本次要解析的是哪个入口，否则模型可能套用别的组件名
        StringBuilder guidance = new StringBuilder("本次解析的组件入口是 ").append(entryPath)
                .append("，name 与 code 必须对应这个入口本身的组件，不要使用上下文里其它组件的名字。");
        if (!categoryOptions.isEmpty()) {
            guidance.append("\n可选组件分类（categoryName 必须从中原样选择一个）：").append(String.join("、", categoryOptions));
        }
        String ruleName = entryName(entry);
        var generated = draftGenerator.generate(ruleName + extensionOf(entryPath), "BASE", context, guidance.toString(), resolveModel(), deadlineNanos());
        AiDtos.ComponentDraft draft = generated.draft();
        List<String> warnings = generated.warnings();
        // 生成阶段可能误用被引用组件的编码，必须与入口预查保持一致。
        String entryCode = normalizeComponentName(ruleName);
        if (entryCode != null && !entryCode.equalsIgnoreCase(draft.code())) {
            log.warn("模型给出的组件编码与扫描入口不一致，按入口名纠正：entry={}，模型={}，纠正为={}",
                    entryPath, draft.code(), entryCode);
            draft = draft.withCode(entryCode);
        }
        draft = scan.preview(draft, entryPath, resolution);
        if (draft.preview() != null) warnings.addAll(draft.preview().warnings());
        return new GeneratedDraft(draft, warnings, generated.mode());
    }

    /**
     * 保存单个组件草稿
     * 编码被逻辑删除的同名组件占用时不能当成扫描失败：这类冲突只记说明，其余组件照常生成
     *
     * @param repository 仓库信息
     * @param draft 组件草稿
     * @param user 操作用户
     * @return 保存结果
     */
    private SaveOutcome saveDraft(RepositoryDtos.RepositoryItem repository, AiDtos.ComponentDraft draft,
                                  CurrentUser.UserIdentity user, OverwritePolicy policy) {
        Long existing = findComponentId(draft.code());
        if (existing != null) {
            if (policy == OverwritePolicy.SKIP) return SaveOutcome.skipped();
            var version = autoDraftMapper.findWritableDraft(existing, repository.systemId(), user.id());
            if (version == null) return SaveOutcome.blocked("保留已发布、人工维护或其他系统的同编码组件");
            // 覆盖已有组件时版本号在库里已有版本基础上 +1，而不是沿用模型或默认值
            var request = withVersion(toSaveRequest(repository, draft), version);
            adminComponentService.update(existing, request, user);
            return SaveOutcome.ok();
        }
        try {
            adminComponentService.create(toSaveRequest(repository, draft), user);
            return SaveOutcome.ok();
        } catch (BusinessException exception) {
            if (!"COMPONENT_409".equals(exception.code())) throw exception;
            // 组件编码在库里已经存在但不可见：同名组件被逻辑删除后仍占用编码
            return SaveOutcome.blocked("组件编码已被占用（同名组件被删除后仍占用编码，需要单独处理）");
        }
    }

    /**
     * 计算下一个版本号：在库里已有版本的最后一段数字上加 1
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
     * 复制保存请求并替换版本号
     *
     * @param request 原请求
     * @param version 可覆盖草稿的版本与乐观锁
     * @return 新请求
     */
    private static AdminComponentDtos.SaveRequest withVersion(AdminComponentDtos.SaveRequest request, AutoDraftMapper.DraftVersion version) {
        AdminComponentDtos.BasicInfo info = request.basicInfo();
        AdminComponentDtos.BasicInfo updated = new AdminComponentDtos.BasicInfo(info.name(), info.code(),
                info.componentType(), info.categoryId(), info.systemId(), info.departmentId(), info.maintainerName(),
                nextVersion(version.versionNo()), info.tags(), info.summary(), info.usageGuide(), info.accessibilityGuide(),
                info.compatibilityGuide());
        return new AdminComponentDtos.SaveRequest(updated, request.props(), request.events(), request.slots(),
                request.methods(), request.cssVariables(), request.dependencies(), request.examples(),
                request.imageIds(), version.versionLock(), request.preview());
    }

    /**
     * 将 AI 草稿转换为组件聚合保存请求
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
                        ComponentDependencyType.normalize(item.dependencyType(), true), item.required(), item.description(), item.sortNo()))
                .toList();
        List<AdminComponentDtos.ExampleItem> examples = draft.examples().stream()
                .map(item -> new AdminComponentDtos.ExampleItem(null, item.title(), item.framework(), item.description(),
                        item.sourceCode(), item.sortNo()))
                .toList();
        return new AdminComponentDtos.SaveRequest(basicInfo, props, events, slots, methods, cssVariables,
                dependencies, examples, null, null, draft.preview());
    }

    /**
     * 按组件编码查询现有组件主键
     *
     * @param code 组件编码
     * @return 组件主键
     */
    private Long findComponentId(String code) {
        if (code == null || code.isBlank()) return null;
        return autoDraftMapper.findComponentId(code.trim());
    }

    /**
     * 查询系统最近成功提交号
     *
     * @param systemId 系统主键
     * @return 提交号
     */
    private String lastSuccessCommit(Long systemId) {
        return autoDraftMapper.findLastSuccessCommit(systemId);
    }

    /**
     * 保存自动草稿执行日志，主键显式使用 Sequence
     *
     * @param systemId 系统主键
     * @param commit 提交号
     * @param status 执行状态
     * @param count 生成数量
     * @param skipped 被判定为非组件文件而跳过的数量
     * @param error 错误信息
     */
    private void saveLog(Long systemId, String commit, String status, int count, int skipped, String error) {
        try {
            autoDraftMapper.insertLog(systemId, commit, status, count, skipped, logSummary(error), properties.getSystemUserId());
        } catch (RuntimeException failure) {
            // 日志库异常不能打断后续仓库，也不能把已保存的草稿误报为生成失败。
            log.error("自动扫描日志写入失败，system={}，commit={}，status={}，生成={}，异常类型={}",
                    systemId, commit, status, count, failure.getClass().getSimpleName());
        }
    }

    /** 兼容 Oracle VARCHAR2(2000 BYTE)，在完整 Unicode 字符边界截断。 */
    static String logSummary(String message) {
        if (message == null) return null;
        int bytes = 0;
        for (int offset = 0; offset < message.length();) {
            int cp = message.codePointAt(offset);
            bytes += cp < 0x80 ? 1 : cp < 0x800 ? 2 : cp < 0x10000 ? 3 : 4;
            if (bytes > 1997) return message.substring(0, offset) + "...";
            offset += Character.charCount(cp);
        }
        return message;
    }

    /**
     * 构造后台自动任务的系统管理员身份
     *
     * @return 用户身份
     */
    private CurrentUser.UserIdentity systemUser() {
        return new CurrentUser.UserIdentity(properties.getSystemUserId(), "system", "系统", null, List.of("ADMIN"));
    }

    /**
     * 解析自动草稿使用的启用模型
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
     * 计算单次模型调用截止时间
     *
     * @return 纳秒截止值
     */
    private long deadlineNanos() {
        return System.nanoTime() + taskTimeout.toNanos();
    }


    /**
     * 草稿保存结果
     *
     * @param saved 是否已保存
     * @param note 未保存时的说明，非失败原因
     */
    private record SaveOutcome(boolean saved, String note) {
        /**
         * 保存成功
         *
         * @return 结果
         */
        static SaveOutcome ok() {
            return new SaveOutcome(true, null);
        }

        /**
         * 按覆盖策略跳过
         *
         * @return 结果
         */
        static SaveOutcome skipped() {
            return new SaveOutcome(false, null);
        }

        /**
         * 被占用而无法保存
         *
         * @param note 说明
         * @return 结果
         */
        static SaveOutcome blocked(String note) {
            return new SaveOutcome(false, note);
        }
    }

    /**
     * 提取入口路径的文件扩展名，未知时默认 `.vue`
     */
    private static String extensionOf(String path) {
        if (path == null) return ".vue";
        int dot = path.lastIndexOf('.');
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        if (dot <= slash || dot < 0) return ".vue";
        String ext = path.substring(dot).toLowerCase(java.util.Locale.ROOT);
        return (".vue".equals(ext) || ".tsx".equals(ext) || ".jsx".equals(ext)) ? ext : ".vue";
    }

    /**
     * 自动生成草稿及其警告和模式
     */
    private record GeneratedDraft(AiDtos.ComponentDraft draft, List<String> warnings, String mode) {
    }
}
