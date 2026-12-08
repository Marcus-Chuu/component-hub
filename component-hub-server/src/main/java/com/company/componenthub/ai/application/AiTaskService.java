package com.company.componenthub.ai.application;

import com.company.componenthub.ai.dto.AiDtos;
import com.company.componenthub.ai.infrastructure.mapper.AiTaskMapper;
import com.company.componenthub.ai.model.ModelGateway;
import com.company.componenthub.ai.tools.RepoFileReader;
import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.category.application.CategoryService;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.file.application.FileObjectService;
import com.company.componenthub.repository.dto.RepositoryDtos;
import com.company.componenthub.repository.application.RepositoryService;
import com.company.componenthub.repository.application.RepositoryWorktreeService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.tika.Tika;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

/**
 * description : AI 组件解析应用服务，编排仓库/文件读取、模型生成、规则兜底和结果持久化
 */
@Service
public class AiTaskService {
    private static final Logger log = LoggerFactory.getLogger(AiTaskService.class);

    /**
     * 支持自动解析的组件源码扩展名
     */
    static final List<String> CODE_EXTENSIONS = List.of(".vue", ".ts", ".tsx", ".js", ".jsx", ".json", ".md", ".txt");

    /**
     * 任务数据访问
     */
    private final AiTaskMapper taskMapper;

    /**
     * 当前用户
     */
    private final CurrentUser currentUser;

    /**
     * 仓库服务
     */
    private final RepositoryService repositoryService;

    /**
     * 仓库工作区服务
     */
    private final RepositoryWorktreeService repositoryWorktreeService;

    /**
     * 文件对象服务
     */
    private final FileObjectService fileService;

    /**
     * 模型网关
     */
    private final ModelGateway modelGateway;

    /**
     * 规则解析器
     */
    private final RuleDraftParser ruleParser;

    /**
     * 分类服务：把可用分类作为闭集交给模型
     */
    private final CategoryService categoryService;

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
     * 审计服务
     */
    private final AuditService auditService;

    /**
     * SSE 事件发布器
     */
    private final AiTaskEventPublisher eventPublisher;

    /**
     * 异步执行器
     */
    private final Executor executor;

    /**
     * 上下文大小上限（字节）
     */
    private final int maxContextBytes;

    /**
     * 任务超时时间
     */
    private final Duration taskTimeout;

    /**
     * description : 创建 AI 任务服务并注入任务编排依赖
     *
     * @param taskMapper 任务数据访问
     * @param currentUser 当前用户
     * @param repositoryService 仓库服务
     * @param repositoryWorktreeService 仓库工作区服务
     * @param fileService 文件服务
     * @param modelGateway 模型网关
     * @param ruleParser 规则解析器
     * @param previewAssembler 预览组装器
     * @param previewBundle 预览依赖打包器
     * @param objectMapper JSON 映射器
     * @param auditService 审计服务
     * @param eventPublisher 事件发布器
     * @param executor 任务执行器
     * @param maxContextBytes 最大上下文字节数
     * @param taskTimeout 任务超时时长
     */
    public AiTaskService(AiTaskMapper taskMapper, CurrentUser currentUser, RepositoryService repositoryService,
                         RepositoryWorktreeService repositoryWorktreeService, FileObjectService fileService,
                          ModelGateway modelGateway, RuleDraftParser ruleParser,
                          PreviewAssembler previewAssembler, PreviewVendorBundler previewBundle,
                          ObjectMapper objectMapper, AuditService auditService,
                          AiTaskEventPublisher eventPublisher, CategoryService categoryService,
                         @Qualifier("aiTaskExecutor") Executor executor,
                         @Value("${component-hub.ai.max-context-bytes:2097152}") int maxContextBytes,
                         @Value("${component-hub.ai.task-timeout:180s}") Duration taskTimeout) {
        this.taskMapper = taskMapper;
        this.currentUser = currentUser;
        this.repositoryService = repositoryService;
        this.repositoryWorktreeService = repositoryWorktreeService;
        this.fileService = fileService;
        this.modelGateway = modelGateway;
        this.ruleParser = ruleParser;
        this.previewAssembler = previewAssembler;
        this.previewBundle = previewBundle;
        this.objectMapper = objectMapper;
        this.auditService = auditService;
        this.eventPublisher = eventPublisher;
        this.categoryService = categoryService;
        this.executor = executor;
        this.maxContextBytes = maxContextBytes;
        this.taskTimeout = taskTimeout;
    }

    /**
     * description : 查询前端允许选择的模型
     *
     * @return AI 配置
     */
    @Transactional(readOnly = true)
    public AiDtos.AiConfig config() {
        List<AiDtos.ModelOption> models = modelGateway.models().stream()
                .map(item -> new AiDtos.ModelOption(item.code(), item.name())).toList();
        return new AiDtos.AiConfig(models, modelGateway.defaultModelName());
    }

    /**
     * description : 创建仓库解析任务并异步执行
     *
     * @param request 仓库任务参数
     * @return 新任务
     */
    @Transactional
    public AiDtos.TaskCreated createRepositoryTask(AiDtos.RepositoryTaskRequest request) {
        CurrentUser.UserIdentity user = currentUser.required();
        RepositoryDtos.RepositoryItem repository = repositoryService.findBySystem(request.systemId());
        if (!repository.enabled()) throw new BusinessException("REPOSITORY_DISABLED", "系统仓库已停用，请改用单文件解析");
        String modelName = resolveModel(request.modelName());
        Long taskId = insertTask("REPOSITORY", request.systemId(), request.componentType(), request.entryPath(),
                request.branch() == null || request.branch().isBlank() ? repository.defaultBranch() : request.branch(),
                request.guidance(), null, modelName, user.id());
        runAfterCommit(() -> processRepository(taskId, request, repository, modelName, user.id()));
        auditService.success(user.id(), "AI_PARSE_CREATE", "AI_PARSE_TASK", taskId, "REPOSITORY");
        return new AiDtos.TaskCreated(taskId);
    }

    /** 上传组件用于定位仓库入口，任务仍按仓库模式读取完整依赖上下文。 */
    @Transactional
    public AiDtos.TaskCreated createRepositoryUploadTask(Long systemId, String componentType, String branch,
                                                         String requestedModel, String guidance, MultipartFile file) {
        CurrentUser.UserIdentity user = currentUser.required();
        RepositoryDtos.RepositoryItem repository = repositoryService.findBySystem(systemId);
        if (!repository.enabled()) throw new BusinessException("REPOSITORY_DISABLED", "系统仓库已停用，请改用单文件解析");
        String name = RepositoryUploadLocator.fileName(file.getOriginalFilename());
        if (CODE_EXTENSIONS.stream().noneMatch(extension -> name.toLowerCase(java.util.Locale.ROOT).endsWith(extension))) {
            throw new BusinessException("FILE_TYPE", "仓库解析请选择 Vue / TS / JS / JSON / MD / TXT 文件");
        }
        if (!List.of("BASE", "BUSINESS").contains(componentType == null ? "" : componentType)) {
            throw new BusinessException("AI_COMPONENT_TYPE", "请选择有效的组件类型");
        }
        String modelName = resolveModel(requestedModel);
        String selectedBranch = branch == null || branch.isBlank() ? repository.defaultBranch() : branch;
        FileObjectService.FileItem stored = fileService.uploadAiSource(file);
        AiDtos.RepositoryTaskRequest request = new AiDtos.RepositoryTaskRequest(
                systemId, componentType, selectedBranch, name, guidance, modelName);
        Long taskId = insertTask("REPOSITORY", systemId, componentType, name, selectedBranch,
                guidance, stored.id(), modelName, user.id());
        // 异步任务读取持久化文件，不持有请求结束后会被清理的 MultipartFile。
        runAfterCommit(() -> processRepository(taskId, request, repository, modelName, user.id(), stored.id()));
        auditService.success(user.id(), "AI_PARSE_CREATE", "AI_PARSE_TASK", taskId, "REPOSITORY_UPLOAD");
        return new AiDtos.TaskCreated(taskId);
    }

    /**
     * description : 保存上传文件并创建单文件解析任务
     *
     * @param systemId 系统主键
     * @param componentType 组件类型
     * @param requestedModel 模型
     * @param guidance 引导说明
     * @param file 文件
     * @return 新任务
     */
    @Transactional
    public AiDtos.TaskCreated createFileTask(Long systemId, String componentType, String requestedModel,
                                              String guidance, MultipartFile file) {
        CurrentUser.UserIdentity user = currentUser.required();
        repositoryService.assertEnabledSystemScope(systemId);
        String modelName = resolveModel(requestedModel);
        FileObjectService.FileItem stored = fileService.uploadAiSource(file);
        Long taskId = insertTask("FILE", systemId, componentType, file.getOriginalFilename(), null, guidance,
                stored.id(), modelName, user.id());
        runAfterCommit(() -> processFile(taskId, file.getOriginalFilename(), componentType, modelName,
                guidance, stored.id(), user.id()));
        auditService.success(user.id(), "AI_PARSE_CREATE", "AI_PARSE_TASK", taskId, "FILE");
        return new AiDtos.TaskCreated(taskId);
    }

    /**
     * description : 在当前事务提交后异步执行任务，避免异步线程读到未提交的文件/任务数据
     *
     * @param task 待执行任务
     */
    private void runAfterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    CompletableFuture.runAsync(task, executor);
                }
            });
        } else {
            CompletableFuture.runAsync(task, executor);
        }
    }

    /**
     * description : 查询任务状态并校验访问权限
     *
     * @param id 任务主键
     * @return 任务状态
     */
    @Transactional(readOnly = true)
    public AiDtos.TaskStatus status(Long id) {
        CurrentUser.UserIdentity user = currentUser.required();
        AiTaskMapper.AiTaskRow row = taskRow(id);
        assertTaskScope(user, row.createdBy());
        return toStatus(row);
    }

    /**
     * description : 查询并反序列化任务结果
     *
     * @param id 任务主键
     * @return 任务结果
     */
    @Transactional(readOnly = true)
    public AiDtos.TaskResult result(Long id) {
        CurrentUser.UserIdentity user = currentUser.required();
        AiTaskMapper.AiTaskRow task = taskRow(id);
        assertTaskScope(user, task.createdBy());
        AiTaskMapper.AiResultRow row = taskMapper.findResult(id);
        if (row == null) throw new BusinessException("AI_RESULT_404", "解析结果尚未生成");
        try {
            AiDtos.ComponentDraft draft = objectMapper.readValue(row.resultJson(), AiDtos.ComponentDraft.class);
            List<String> warnings = row.warningsJson() == null ? List.of() : objectMapper.readValue(
                    row.warningsJson(), objectMapper.getTypeFactory().constructCollectionType(List.class, String.class));
            return new AiDtos.TaskResult(id, normalizeDraft(draft, task.componentType()), task.sourceType(),
                    row.sourceSummary(), row.confidence() == null ? null : row.confidence().doubleValue(), warnings,
                    row.generationMode(), task.modelName());
        } catch (JsonProcessingException exception) {
            throw new BusinessException("AI_RESULT_INVALID", "解析结果格式异常");
        }
    }

    /**
     * description : 取消待执行或执行中的任务
     *
     * @param id 任务主键
     */
    @Transactional
    public void cancel(Long id) {
        CurrentUser.UserIdentity user = currentUser.required();
        AiTaskMapper.AiTaskRow row = taskRow(id);
        assertTaskScope(user, row.createdBy());
        taskMapper.cancel(id, user.id());
        emit(id, "task-failed", "cancelled", row.progress(), "任务已取消");
        completeEmitters(id);
    }

    /**
     * description : 订阅任务 SSE 事件
     *
     * @param id 任务主键
     * @return SSE 连接
     */
    public SseEmitter subscribe(Long id) {
        return eventPublisher.subscribe(id, status(id), taskTimeout);
    }

    /**
     * description : 执行仓库解析主流程
     *
     * @param taskId 任务主键
     * @param request 请求
     * @param repository 仓库配置
     * @param modelName 模型
     * @param userId 用户主键
     */
    private void processRepository(Long taskId, AiDtos.RepositoryTaskRequest request,
                                   RepositoryDtos.RepositoryItem repository, String modelName, Long userId) {
        processRepository(taskId, request, repository, modelName, userId, null);
    }

    private void processRepository(Long taskId, AiDtos.RepositoryTaskRequest request,
                                   RepositoryDtos.RepositoryItem repository, String modelName, Long userId, Long uploadedFileId) {
        try {
            start(taskId, "repository-config", 5, "读取仓库配置");
            Path workTree = prepareRepository(taskId, repository, request.branch());
            progress(taskId, "locate-entry", 25, "定位组件入口");
            Path entry = uploadedFileId == null ? locateEntry(workTree, request.entryPath())
                    : RepositoryUploadLocator.locate(workTree, request.entryPath(), fileService.content(uploadedFileId));
            String entryPath = workTree.relativize(entry).toString().replace('\\', '/');
            progress(taskId, "dependency-analysis", 45, "分析组件依赖与相邻文件");
            RepositoryImportGraph.Result resolution = RepositoryImportGraph.resolve(workTree, entry, maxContextBytes,
                    repository.pathAliases());
            String context = resolution.context();
            saveSource(taskId, "仓库 " + repository.systemName() + " · " + repository.repoUrl() + " · " + workTree.relativize(entry),
                    commitId(workTree), uploadedFileId, context, userId);
            RepoFileReader.bind(workTree);
            try {
                generate(taskId, entryPath, request.componentType(), modelName, request.guidance(), resolution,
                        userId, false, workTree);
            } finally {
                RepoFileReader.unbind();
            }
        } catch (Exception exception) {
            fail(taskId, exception);
        }
    }

    /**
     * description : 执行单文件解析主流程
     *
     * @param taskId 任务主键
     * @param sourceName 文件名
     * @param componentType 组件类型
     * @param modelName 模型
     * @param guidance 引导说明
     * @param fileId 文件主键
     * @param userId 用户主键
     */
    private void processFile(Long taskId, String sourceName, String componentType, String modelName,
                             String guidance, Long fileId, Long userId) {
        try {
            start(taskId, "file-upload", 10, "读取上传文件");
            byte[] content = fileService.content(fileId);
            progress(taskId, "text-extraction", 32, "抽取文件内容");
            String text = new Tika().parseToString(new ByteArrayInputStream(content));
            if (text == null || text.isBlank()) throw new BusinessException("AI_FILE_EMPTY", "文件没有可解析的文本内容");
            if (text.getBytes(StandardCharsets.UTF_8).length > maxContextBytes) {
                text = truncate(text, maxContextBytes);
            }
            saveSource(taskId, "单文件 " + sourceName, null, fileId, text, userId);
            generate(taskId, sourceName, componentType, modelName, guidance,
                    new RepositoryImportGraph.Result(text, List.of(), List.of(), Map.of()), userId, true, null);
        } catch (Exception exception) {
            fail(taskId, exception);
        }
    }

    /**
     * description : 调用模型生成草稿，失败时执行规则解析兜底
     *
     * @param taskId 任务主键
     * @param sourceName 文件名
     * @param componentType 组件类型
     * @param modelName 模型名称
     * @param guidance 引导说明
     * @param resolution 入口依赖解析结果，单文件模式为仅含文本的结果
     * @param userId 用户主键
     * @param fileMode 是否单文件
     * @param workTree 组件仓库工作目录，单文件模式为 null
     */
    private void generate(Long taskId, String sourceName, String componentType, String modelName, String guidance,
                          RepositoryImportGraph.Result resolution, Long userId, boolean fileMode, Path workTree) throws Exception {
        String context = resolution.context();
        progress(taskId, "ai-generation", 62, "生成结构化组件草稿");
        log.info("AI 模型生成开始：task={}，来源={}，模型={}，上下文 {} 字符，网关状态={}",
                taskId, sourceName, modelName, context == null ? 0 : context.length(), modelGateway.check().message());
        AiDtos.ComponentDraft draft = null;
        String mode = "MODEL";
        List<String> warnings = new ArrayList<>();
        Exception modelFailure = null;
        long deadlineNanos = System.nanoTime() + taskTimeout.toNanos();
        for (int attempt = 0; attempt < 2 && draft == null; attempt++) {
            try {
                String raw = generateBeforeDeadline(context, categoryGuidance(guidance, componentType), modelName, deadlineNanos);
                draft = normalizeDraft(readDraft(raw, objectMapper), componentType);
            } catch (Exception exception) {
                modelFailure = exception;
                log.warn("模型调用失败：task={}，模型={}，第 {} 次尝试，异常类型={}，异常信息={}，将重试或规则兜底",
                        taskId, modelName, attempt + 1, exception.getClass().getSimpleName(), exception.getMessage(), exception);
                if (attempt == 0 && System.nanoTime() < deadlineNanos) Thread.sleep(1000);
            }
        }
        if (draft == null) {
            mode = "RULE_FALLBACK";
            log.warn("模型生成失败，回退规则解析：task={}，失败原因={}",
                    taskId, modelFailure == null ? "模型未配置" : modelFailure.getMessage());
            draft = ruleParser.parse(sourceName, componentType, context);
            warnings.add("模型未配置或调用失败，当前结果由规则解析生成，请完整人工检查。");
            if (modelFailure != null && modelGateway.check().available()) {
                warnings.add("模型调用失败，已执行有限重试和密钥切换。");
            }
            emit(taskId, "warning", "rule-fallback", 78, warnings.getFirst());
        }
        draft = withPreview(draft, previewBundle.enrich(
                previewAssembler.assemble(sourceName, context, draft, fileMode, resolution.aliases()),
                workTree, resolution.aliases()));
        if (draft.preview() != null) warnings.addAll(draft.preview().warnings());
        if (fileMode) warnings.add("单文件缺少完整依赖上下文，请重点检查类型、事件参数和示例代码。");
        progress(taskId, "result-validation", 86, "校验并整理生成结果");
        String resultJson = objectMapper.writeValueAsString(draft);
        String warningsJson = objectMapper.writeValueAsString(warnings);
        if (isCancelled(taskId)) return;
        taskMapper.insertResult(taskId, resultJson,
                mode.equals("MODEL") ? new BigDecimal("0.92") : new BigDecimal("0.55"), warningsJson, mode, userId);
        taskMapper.complete(taskId, mode.equals("MODEL") ? modelName : "规则解析", userId);
        emit(taskId, "task-completed", "completed", 100, "解析完成");
        auditService.success(userId, "AI_PARSE_COMPLETE", "AI_PARSE_TASK", taskId, mode);
        completeEmitters(taskId);
    }

    /**
     * description : 在任务截止时间内调用模型
     *
     * @param context 上下文
     * @param guidance 引导说明
     * @param modelName 模型名称
     * @param deadlineNanos 截止纳秒时间
     * @return 模型原始响应
     */
    private String generateBeforeDeadline(String context, String guidance, String modelName, long deadlineNanos) throws Exception {
        return generateWithDeadline(modelGateway, context, guidance, modelName, deadlineNanos);
    }

    /**
     * description : 使用可取消 Future 执行限时模型调用
     *
     * @param gateway 模型网关
     * @param context 上下文
     * @param guidance 引导说明
     * @param modelName 模型名称
     * @param deadlineNanos 截止纳秒时间
     * @return 模型原始响应
     */
    static String generateWithDeadline(ModelGateway gateway, String context, String guidance, String modelName,
                                       long deadlineNanos) throws Exception {
        return generateWithDeadline(gateway, null, context, guidance, modelName, deadlineNanos);
    }

    /**
     * description : 使用可取消 Future 执行限时模型调用，可指定系统提示词
     *
     * @param gateway 模型网关
     * @param systemPrompt 系统提示词，null 表示使用网关默认提示词
     * @param context 上下文
     * @param guidance 引导说明
     * @param modelName 模型名称
     * @param deadlineNanos 截止纳秒时间
     * @return 模型原始响应
     */
    static String generateWithDeadline(ModelGateway gateway, String systemPrompt, String context, String guidance,
                                       String modelName, long deadlineNanos) throws Exception {
        Path repository = RepoFileReader.boundRepository();
        return callBeforeDeadline(() -> {
            if (repository != null) RepoFileReader.bind(repository);
            try {
                return systemPrompt == null ? gateway.generate(context, guidance, modelName)
                        : gateway.generateWithSystem(systemPrompt, context, guidance, modelName);
            } finally { RepoFileReader.unbind(); }
        }, deadlineNanos);
    }

    static String callBeforeDeadline(java.util.concurrent.Callable<String> call, long deadlineNanos) throws Exception {
        long remainingNanos = deadlineNanos - System.nanoTime();
        if (remainingNanos <= 0) throw new TimeoutException("AI 解析总超时");
        FutureTask<String> future = new FutureTask<>(call);
        Thread worker = Thread.ofVirtual().name("ai-model-call").start(future);
        try {
            return future.get(remainingNanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException exception) {
            future.cancel(true);
            worker.interrupt();
            throw exception;
        } catch (ExecutionException exception) {
            // 解包 Future 包装，让网络/HTTP/限流等根因（如 “request was interrupted”）直接暴露到上层日志
            Throwable cause = exception.getCause();
            if (cause instanceof Exception root) throw root;
            throw exception;
        } catch (InterruptedException exception) {
            future.cancel(true);
            worker.interrupt();
            Thread.currentThread().interrupt();
            throw exception;
        }
    }

    /**
     * description : 从序列取非空主键并新增 AI 任务
     *
     * @param sourceType 来源类型
     * @param systemId 系统主键
     * @param componentType 组件类型
     * @param entryPath 入口路径
     * @param branch 分支
     * @param guidance 引导说明
     * @param fileId 文件主键
     * @param modelName 模型名称
     * @param userId 用户主键
     * @return 新任务主键
     */
    private Long insertTask(String sourceType, Long systemId, String componentType, String entryPath,
                            String branch, String guidance, Long fileId, String modelName, Long userId) {
        Long id = taskMapper.nextTaskId();
        if (id == null) throw new IllegalStateException("Oracle AI 任务主键序列未返回值");
        taskMapper.insertTask(id, sourceType, systemId, componentType, entryPath, branch, guidance, fileId,
                modelName, userId);
        return id;
    }

    /**
     * description : 启动任务并发布开始事件
     *
     * @param id 任务主键
     * @param stage 阶段
     * @param progress 进度
     * @param message 消息
     */
    private void start(Long id, String stage, int progress, String message) {
        taskMapper.start(id, stage, progress);
        emit(id, "task-started", stage, progress, message);
    }

    /**
     * description : 更新任务进度并发布阶段事件
     *
     * @param id 任务主键
     * @param stage 阶段
     * @param progress 进度
     * @param message 消息
     */
    private void progress(Long id, String stage, int progress, String message) {
        if (isCancelled(id)) throw new BusinessException("AI_CANCELLED", "任务已取消");
        taskMapper.updateProgress(id, stage, progress);
        emit(id, "stage-progress", stage, progress, message);
    }

    /**
     * description : 记录任务失败、审计并关闭 SSE
     *
     * @param id 任务主键
     * @param exception 异常
     */
    private void fail(Long id, Exception exception) {
        if (isCancelled(id)) return;
        String code = exception instanceof BusinessException business ? business.code() : "AI_TASK_FAILED";
        String message = exception instanceof BusinessException ? exception.getMessage() : "解析失败，请检查来源配置后重试";
        if (exception instanceof BusinessException business) {
            log.warn("AI 解析任务 {} 业务失败（code={}）：{}", id, business.code(), business.getMessage());
        } else {
            log.error("AI 解析任务 {} 失败（code={}）：{}", id, code, message, exception);
        }
        taskMapper.fail(id, code, message);
        Long userId = taskRow(id).createdBy();
        auditService.failed(userId, "AI_PARSE_FAILED", "AI_PARSE_TASK", id, code + ": " + message);
        emit(id, "task-failed", "failed", 100, message);
        completeEmitters(id);
    }

    /**
     * description : 保存解析来源摘要和上下文 Hash，主键显式使用 Sequence
     *
     * @param taskId 任务主键
     * @param summary 摘要
     * @param commitId 提交号
     * @param fileId 文件主键
     * @param context 上下文
     * @param userId 用户主键
     */
    private void saveSource(Long taskId, String summary, String commitId, Long fileId, String context, Long userId) {
        taskMapper.insertSource(taskId, truncate(summary, 1900), commitId, fileId, sha256(context), userId);
    }

    /**
     * description : 拉取或复用仓库工作区
     *
     * @param taskId 任务主键
     * @param repository 仓库信息
     * @param requestedBranch 分支
     * @return 仓库工作目录
     */
    private Path prepareRepository(Long taskId, RepositoryDtos.RepositoryItem repository, String requestedBranch) throws Exception {
        progress(taskId, "repository-sync", 15, "拉取或复用仓库缓存");
        return repositoryWorktreeService.checkout(repository, requestedBranch);
    }

    /**
     * description : 在仓库安全范围内定位组件入口
     *
     * @param workTree 工作目录
     * @param entryPath 入口路径
     * @return 入口文件
     */
    private Path locateEntry(Path workTree, String entryPath) throws IOException {
        String requested = entryPath == null ? "" : entryPath.trim().replace('\\', '/');
        Path direct = workTree.resolve(requested).normalize();
        if (direct.startsWith(workTree) && Files.isRegularFile(direct)) return direct;
        String needle = requested.contains("/") ? requested.substring(requested.lastIndexOf('/') + 1) : requested;
        String normalizedNeedle = needle.replaceFirst("\\.[^.]+$", "").toLowerCase();
        try (Stream<Path> stream = Files.walk(workTree, 12)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> CODE_EXTENSIONS.stream().anyMatch(ext -> path.getFileName().toString().toLowerCase().endsWith(ext)))
                    .filter(path -> path.getFileName().toString().toLowerCase().replaceFirst("\\.[^.]+$", "").contains(normalizedNeedle))
                    .findFirst().orElseThrow(() -> new BusinessException("AI_ENTRY_404", "未找到组件入口，请检查路径或组件名称"));
        }
    }

    /**
     * description : 读取入口文件及其 import 关联依赖，组装模型上下文与预览源码包
     *
     * @param workTree 工作目录
     * @param entry 入口文件
     * @param maxContextBytes 最大上下文字节数
     * @return 模型上下文
     */
    static String buildRepositoryContext(Path workTree, Path entry, int maxContextBytes) throws IOException {
        return RepositoryImportGraph.resolve(workTree, entry, maxContextBytes).context();
    }
    /**
     * description : 读取仓库当前提交号
     *
     * @param workTree 工作目录
     * @return Git 提交号
     */
    private String commitId(Path workTree) {
        return repositoryWorktreeService.commitId(workTree);
    }

    /**
     * description : 清理模型代码块并反序列化组件草稿
     *
     * @param raw 原始响应
     * @param objectMapper JSON 映射器
     * @return 组件草稿
     */
    static AiDtos.ComponentDraft readDraft(String raw, ObjectMapper objectMapper) throws JsonProcessingException {
        String text = raw == null ? "" : raw.trim();
        if (text.startsWith("```")) {
            text = text.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
        }
        JsonNode root = objectMapper.readTree(text);
        coerceTextField(root.path("props"), "optionalValues");
        coerceTextField(root.path("events"), "callbackParams");
        coerceTextField(root.path("slots"), "slotProps");
        coerceTextField(root.path("methods"), "methodParams");
        return objectMapper.treeToValue(root, AiDtos.ComponentDraft.class);
    }

    /**
     * description : 将模型返回的数组或对象字段兼容转换成文本
     *
     * @param rows 字段节点
     * @param fieldName 字段名
     */
    static void coerceTextField(JsonNode rows, String fieldName) {
        if (!rows.isArray()) return;
        for (JsonNode row : rows) {
            if (!(row instanceof ObjectNode objectRow)) continue;
            JsonNode value = objectRow.get(fieldName);
            if (value == null || value.isNull() || value.isTextual()) continue;
            if (value.isArray()) {
                List<String> items = new ArrayList<>();
                for (JsonNode item : value) {
                    items.add(item.isTextual() ? item.textValue() : item.toString());
                }
                objectRow.put(fieldName, String.join(", ", items));
            } else {
                objectRow.put(fieldName, value.isValueNode() ? value.asText() : value.toString());
            }
        }
    }

    /**
     * description : 在用户引导说明后追加数据库里的可选分类，让模型在闭集内给出 categoryName
     *
     * @param guidance 用户引导说明
     * @param componentType 组件类型
     * @return 带分类选项的引导说明
     */
    private String categoryGuidance(String guidance, String componentType) {
        String base = guidance == null ? "" : guidance.trim();
        // 手动导入时不知道最终落库部门，这里给出全部启用分类，编辑页会按同名分类再校验一次
        List<String> names = categoryService.optionNames(componentType, null);
        if (names.isEmpty()) return base;
        String hint = "可选组件分类（categoryName 必须从中原样选择一个）：" + String.join("、", names);
        return base.isEmpty() ? hint : base + "\n" + hint;
    }

    /**
     * description : 补齐草稿默认值并约束组件类型
     *
     * @param draft 草稿
     * @param componentType 组件类型
     * @return 规范化草稿
     */
    static AiDtos.ComponentDraft normalizeDraft(AiDtos.ComponentDraft draft, String componentType) {
        return new AiDtos.ComponentDraft(defaultString(draft.name(), "未命名组件"), defaultString(draft.code(), "Component"),
                normalizeComponentType(componentType),
                defaultString(draft.summary(), ""), defaultString(draft.usageGuide(), ""),
                defaultString(draft.accessibilityGuide(), ""), defaultString(draft.compatibilityGuide(), ""),
                draft.tags() == null ? List.of() : draft.tags(), draft.props() == null ? List.of() : draft.props(),
                draft.events() == null ? List.of() : draft.events(), draft.slots() == null ? List.of() : draft.slots(),
                draft.methods() == null ? List.of() : draft.methods(),
                draft.cssVariables() == null ? List.of() : draft.cssVariables(),
                draft.dependencies() == null ? List.of() : draft.dependencies(),
                draft.examples() == null ? List.of() : draft.examples(), draft.preview(),
                defaultString(draft.categoryName(), ""));
    }

    /**
     * description : 向组件草稿附加动态预览
     *
     * @param draft 草稿
     * @param preview 预览
     * @return 新草稿
     */
    static AiDtos.ComponentDraft withPreview(AiDtos.ComponentDraft draft,
                                              com.company.componenthub.component.dto.CatalogDtos.ComponentPreview preview) {
        return new AiDtos.ComponentDraft(draft.name(), draft.code(), draft.componentType(), draft.summary(),
                draft.usageGuide(), draft.accessibilityGuide(), draft.compatibilityGuide(), draft.tags(), draft.props(),
                draft.events(), draft.slots(), draft.methods(), draft.cssVariables(), draft.dependencies(),
                draft.examples(), preview, draft.categoryName());
    }

    /**
     * description : 约束组件类型为数据库枚举
     *
     * @param componentType 组件类型
     * @return BASE 或 BUSINESS
     */
    static String normalizeComponentType(String componentType) {
        return "BUSINESS".equalsIgnoreCase(componentType) ? "BUSINESS" : "BASE";
    }

    /**
     * description : 校验请求模型是否已配置并启用
     *
     * @param requestedModel 请求模型
     * @return 模型编码
     */
    private String resolveModel(String requestedModel) {
        String selected = requestedModel == null || requestedModel.isBlank()
                ? modelGateway.defaultModelName() : requestedModel.trim();
        return modelGateway.models().stream().map(ModelGateway.ModelOption::code)
                .filter(selected::equals).findFirst()
                .orElseThrow(() -> new BusinessException("AI_MODEL_400", "所选模型未配置或已停用"));
    }

    /**
     * description : 查询必须存在的任务
     *
     * @param id 任务主键
     * @return 任务投影
     */
    private AiTaskMapper.AiTaskRow taskRow(Long id) {
        AiTaskMapper.AiTaskRow row = taskMapper.findTask(id);
        if (row == null) throw new BusinessException("AI_TASK_404", "解析任务不存在");
        return row;
    }

    /**
     * description : 将持久化投影转换为任务状态 DTO
     *
     * @param row 任务投影
     * @return 任务状态
     */
    private AiDtos.TaskStatus toStatus(AiTaskMapper.AiTaskRow row) {
        return new AiDtos.TaskStatus(row.id(), row.sourceType(), row.status(), row.stage(), row.progress(),
                row.systemId(), row.componentType(), row.entryPath(), row.modelName(), row.errorCode(),
                row.errorMessage(), row.createdAt(), row.updatedAt());
    }

    /**
     * description : 校验任务创建人访问范围
     *
     * @param user 当前用户
     * @param creatorId 创建人主键
     */
    private void assertTaskScope(CurrentUser.UserIdentity user, Long creatorId) {
        if (!user.admin() && !Objects.equals(user.id(), creatorId)) {
            throw new BusinessException("AUTH_403", "不能访问其他用户的解析任务");
        }
    }

    /**
     * description : 判断任务是否已取消
     *
     * @param id 任务主键
     * @return 判断结果
     */
    private boolean isCancelled(Long id) {
        String status = taskMapper.findStatus(id);
        return "CANCELLED".equals(status);
    }

    /**
     * description : 发布任务 SSE 事件
     *
     * @param id 任务主键
     * @param type 事件类型
     * @param stage 阶段
     * @param progress 进度
     * @param message 消息
     */
    private void emit(Long id, String type, String stage, int progress, String message) {
        eventPublisher.emit(id, type, stage, progress, message);
    }

    /**
     * description : 完成任务的全部 SSE 连接
     *
     * @param id 任务主键
     */
    private void completeEmitters(Long id) {
        eventPublisher.complete(id);
    }

    /**
     * description : 按 UTF-8 字节上限截断文本
     *
     * @param value 文本
     * @param maxBytes 最大字节数
     * @return 截断结果
     */
    static String truncate(String value, int maxBytes) {
        if (value == null) return null;
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= maxBytes) return value;
        int chars = Math.min(value.length(), maxBytes / 3);
        while (chars > 0 && value.substring(0, chars).getBytes(StandardCharsets.UTF_8).length > maxBytes) chars--;
        return value.substring(0, chars);
    }

    /**
     * description : 计算上下文 SHA-256
     *
     * @param value 文本
     * @return 十六进制摘要
     */
    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * description : 空白文本使用默认值
     *
     * @param value 文本
     * @param fallback 默认值
     * @return 处理结果
     */
    static String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

}
