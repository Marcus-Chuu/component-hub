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
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.tika.Tika;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * AI 组件解析应用服务，编排仓库/文件读取、模型生成、规则兜底和结果持久化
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
     * 共享草稿生成流程
     */
    private final AiDraftGenerator draftGenerator;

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
     * 上下文大小上限（字节）
     */
    private final int maxContextBytes;

    /**
     * 任务超时时间
     */
    private final Duration taskTimeout;
    private final AiTaskQueue taskQueue;
    private final ThreadLocal<String> taskOwner = new ThreadLocal<>();

    /**
     * 创建 AI 任务服务并注入任务编排依赖
     *
     * @param taskMapper 任务数据访问
     * @param currentUser 当前用户
     * @param repositoryService 仓库服务
     * @param repositoryWorktreeService 仓库工作区服务
     * @param fileService 文件服务
     * @param modelGateway 模型网关
     * @param draftGenerator 共享草稿生成流程
     * @param previewAssembler 预览组装器
     * @param previewBundle 预览依赖打包器
     * @param objectMapper JSON 映射器
     * @param auditService 审计服务
     * @param eventPublisher 事件发布器
     * @param maxContextBytes 最大上下文字节数
     * @param taskTimeout 任务超时时长
     */
    public AiTaskService(AiTaskMapper taskMapper, CurrentUser currentUser, RepositoryService repositoryService,
                         RepositoryWorktreeService repositoryWorktreeService, FileObjectService fileService,
                          ModelGateway modelGateway, AiDraftGenerator draftGenerator,
                          PreviewAssembler previewAssembler, PreviewVendorBundler previewBundle,
                          ObjectMapper objectMapper, AuditService auditService,
                          AiTaskEventPublisher eventPublisher, CategoryService categoryService,
                         @Value("${component-hub.ai.max-context-bytes:2097152}") int maxContextBytes,
                         @Value("${component-hub.ai.task-timeout:180s}") Duration taskTimeout,
                         AiTaskQueue taskQueue) {
        this.taskMapper = taskMapper;
        this.currentUser = currentUser;
        this.repositoryService = repositoryService;
        this.repositoryWorktreeService = repositoryWorktreeService;
        this.fileService = fileService;
        this.modelGateway = modelGateway;
        this.draftGenerator = draftGenerator;
        this.previewAssembler = previewAssembler;
        this.previewBundle = previewBundle;
        this.objectMapper = objectMapper;
        this.auditService = auditService;
        this.eventPublisher = eventPublisher;
        this.categoryService = categoryService;
        this.maxContextBytes = maxContextBytes;
        this.taskTimeout = taskTimeout;
        this.taskQueue = taskQueue;
    }

    /**
     * 查询前端允许选择的模型
     *
     * @return AI 配置
     */
    @Transactional(readOnly = true)
    public AiDtos.AiConfig config() {
        List<AiDtos.ModelOption> models = modelGateway.models().stream()
                .map(item -> new AiDtos.ModelOption(item.code(), item.name())).toList();
        Duration wait = modelGateway.managesCallLifecycle() ? modelGateway.subscriptionTimeout() : taskTimeout;
        return new AiDtos.AiConfig(models, modelGateway.defaultModelName(), wait.toSeconds());
    }

    /**
     * 创建仓库解析任务并异步执行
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
        Long taskId = insertTask("REPOSITORY", systemId, componentType, name, selectedBranch,
                guidance, stored.id(), modelName, user.id());
        // 异步任务读取持久化文件，不持有请求结束后会被清理的 MultipartFile。
        auditService.success(user.id(), "AI_PARSE_CREATE", "AI_PARSE_TASK", taskId, "REPOSITORY_UPLOAD");
        return new AiDtos.TaskCreated(taskId);
    }

    /**
     * 保存上传文件并创建单文件解析任务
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
        auditService.success(user.id(), "AI_PARSE_CREATE", "AI_PARSE_TASK", taskId, "FILE");
        return new AiDtos.TaskCreated(taskId);
    }

    /**
     * 执行已经从数据库领取的任务，并使用发起者当前的权限检查来源
     *
     * @param input 已持久化的任务输入及执行者标识
     */
    public void executeClaimed(AiTaskQueue.Input input) {
        var previous = org.springframework.security.core.context.SecurityContextHolder.getContext();
        taskOwner.set(input.owner());
        try {
            var user = taskQueue.user(input.userId());
            var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("internal-task")
                    .header("alg", "none").subject(Long.toString(user.id()))
                    .claim("employeeNo", user.employeeNo()).claim("name", user.name())
                    .claim("departmentId", user.departmentId()).claim("roles", user.roles()).build();
            var context = org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
            context.setAuthentication(new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt,
                    user.roles().stream().map(role -> new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_" + role)).toList()));
            org.springframework.security.core.context.SecurityContextHolder.setContext(context);
            repositoryService.assertEnabledSystemScope(input.systemId());
            if ("FILE".equals(input.sourceType())) {
                processFile(input.id(), input.entryPath(), input.componentType(), input.modelName(), input.guidance(), input.fileId(), input.userId());
            } else {
                var repository = repositoryService.findBySystem(input.systemId());
                if (!repository.enabled()) throw new BusinessException("REPOSITORY_DISABLED", "系统仓库已停用");
                processRepository(input.id(), new AiDtos.RepositoryTaskRequest(input.systemId(), input.componentType(),
                        input.branch(), input.entryPath(), input.guidance(), input.modelName()), repository,
                        input.modelName(), input.userId(), input.fileId());
            }
        } catch (Exception exception) { fail(input.id(), exception); }
        finally {
            taskOwner.remove();
            org.springframework.security.core.context.SecurityContextHolder.setContext(previous);
        }
    }

    /** 查询当前发起者最近的解析记录，列表范围不因管理员身份而扩大。 */
    @Transactional(readOnly = true)
    public List<AiDtos.TaskStatus> recent() {
        return taskMapper.recent(currentUser.required().id()).stream().map(this::toStatus).toList();
    }

    /** 校验可访问范围后重新排队，旧结果清理及状态竞争由任务队列事务处理。 */
    @Transactional
    public AiDtos.TaskCreated retry(Long id) {
        var user = currentUser.required();
        assertTaskScope(user, taskRow(id).createdBy());
        taskQueue.retry(id);
        auditService.success(user.id(), "AI_PARSE_RETRY", "AI_PARSE_TASK", id, "重新执行已保存的来源");
        return new AiDtos.TaskCreated(id);
    }

    /**
     * 查询任务状态并校验访问权限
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
     * 查询并反序列化任务结果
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
            return new AiDtos.TaskResult(id, AiDraftCodec.normalizeDraft(draft, task.componentType()), task.sourceType(),
                    row.sourceSummary(), row.confidence() == null ? null : row.confidence().doubleValue(), warnings,
                    row.generationMode(), task.modelName());
        } catch (JsonProcessingException exception) {
            throw new BusinessException("AI_RESULT_INVALID", "解析结果格式异常");
        }
    }

    /**
     * 取消待执行或执行中的任务
     *
     * @param id 任务主键
     */
    @Transactional
    public void cancel(Long id) {
        CurrentUser.UserIdentity user = currentUser.required();
        AiTaskMapper.AiTaskRow row = taskRow(id);
        assertTaskScope(user, row.createdBy());
        if (taskMapper.cancel(id, user.id()) == 0) {
            if ("CANCELLED".equals(taskMapper.findStatus(id))) return;
            throw new BusinessException("AI_TASK_409", "任务已结束，无法取消，请刷新任务状态");
        }
        emit(id, "task-failed", "cancelled", row.progress(), "任务已取消");
        completeEmitters(id);
    }

    /**
     * 订阅任务 SSE 事件
     *
     * @param id 任务主键
     * @return SSE 连接
     */
    public SseEmitter subscribe(Long id) {
        Duration connectionTimeout = modelGateway.managesCallLifecycle() ? modelGateway.subscriptionTimeout() : taskTimeout;
        return eventPublisher.subscribe(id, status(id), connectionTimeout);
    }

    /**
     * 执行仓库解析主流程
     *
     * @param taskId 任务主键
     * @param request 请求
     * @param repository 仓库配置
     * @param modelName 模型
     * @param userId 用户主键
     */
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
     * 执行单文件解析主流程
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
     * 调用模型生成草稿，失败时执行规则解析兜底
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
        String owner = taskOwner.get();
        try (var observer = com.company.componenthub.ai.model.ModelCallProgress.observe((stage, message) -> {
            if (Thread.currentThread().isInterrupted() || !taskQueue.mutate(taskId, owner,
                    () -> taskMapper.updateProgress(taskId, stage, 62))) throw new java.util.concurrent.CancellationException();
            emit(taskId, "stage-progress", stage, 62, message);
        })) {
            String context = resolution.context();
            progress(taskId, "ai-generation", 62, "生成结构化组件草稿");
            log.info("AI 模型生成开始：task={}，来源={}，模型={}，上下文 {} 字符，网关状态={}",
                    taskId, sourceName, modelName, context == null ? 0 : context.length(), modelGateway.check().message());
            var generated = draftGenerator.generate(sourceName, componentType, context,
                    categoryGuidance(guidance, componentType), modelName, System.nanoTime() + taskTimeout.toNanos());
            AiDtos.ComponentDraft draft = generated.draft();
            String mode = generated.mode();
            List<String> warnings = generated.warnings();
            if (mode.equals("RULE_FALLBACK")) emit(taskId, "warning", "rule-fallback", 78, warnings.getFirst());
            draft = AiDraftCodec.withPreview(draft, previewBundle.enrich(
                    previewAssembler.assemble(sourceName, context, draft, fileMode, resolution.aliases()),
                    workTree, resolution.aliases()));
            if (draft.preview() != null) warnings.addAll(draft.preview().warnings());
            if (fileMode) warnings.add("单文件缺少完整依赖上下文，请重点检查类型、事件参数和示例代码。");
            progress(taskId, "result-validation", 86, "校验并整理生成结果");
            String resultJson = objectMapper.writeValueAsString(draft);
            String warningsJson = objectMapper.writeValueAsString(warnings);
            if (isCancelled(taskId)) return;
            String finalMode = mode;
            if (!taskQueue.mutate(taskId, taskOwner.get(), () -> {
                taskMapper.insertResult(taskId, resultJson,
                        finalMode.equals("MODEL") ? new BigDecimal("0.92") : new BigDecimal("0.55"), warningsJson, finalMode, userId);
                taskMapper.complete(taskId, finalMode.equals("MODEL") ? modelName : "规则解析", userId);
            })) return;
            emit(taskId, "task-completed", "completed", 100, "解析完成");
            auditService.success(userId, "AI_PARSE_COMPLETE", "AI_PARSE_TASK", taskId, mode);
            completeEmitters(taskId);
        }
    }


    /**
     * 启动任务并发布开始事件
     *
     * @param id 任务主键
     * @param stage 阶段
     * @param progress 进度
     * @param message 消息
     */
    private void start(Long id, String stage, int progress, String message) {
        if (isCancelled(id)) throw new BusinessException("AI_CANCELLED", "任务已结束或执行权已失效");
        if (!taskQueue.mutate(id, taskOwner.get(), () -> taskMapper.updateProgress(id, stage, progress)))
            throw new BusinessException("AI_CANCELLED", "任务已结束或执行权已失效");
        emit(id, "task-started", stage, progress, message);
    }

    /** 通过 Oracle 序列新增待执行任务，来源文件与任务由调用方事务共同提交。 */
    private Long insertTask(String sourceType, Long systemId, String componentType, String entryPath,
                            String branch, String guidance, Long fileId, String modelName, Long userId) {
        Long id = taskMapper.nextTaskId();
        if (id == null) throw new IllegalStateException("Oracle AI 任务主键序列未返回值");
        taskMapper.insertTask(id, sourceType, systemId, componentType, entryPath, branch, guidance, fileId, modelName, userId);
        return id;
    }

    /**
     * 更新任务进度并发布阶段事件
     *
     * @param id 任务主键
     * @param stage 阶段
     * @param progress 进度
     * @param message 消息
     */
    private void progress(Long id, String stage, int progress, String message) {
        if (isCancelled(id)) throw new BusinessException("AI_CANCELLED", "任务已取消");
        if (!taskQueue.mutate(id, taskOwner.get(), () -> taskMapper.updateProgress(id, stage, progress)))
            throw new BusinessException("AI_CANCELLED", "任务已结束或执行权已失效");
        emit(id, "stage-progress", stage, progress, message);
    }

    /**
     * 记录任务失败、审计并关闭 SSE
     *
     * @param id 任务主键
     * @param exception 异常
     */
    private void fail(Long id, Exception exception) {
        if (isCancelled(id)) return;
        String code = exception instanceof BusinessException business ? business.code() : "AI_TASK_FAILED";
        String message = exception instanceof BusinessException ? exception.getMessage() : "解析失败，请检查来源配置后重试";
        if (exception instanceof com.company.componenthub.ai.model.ModelCallException known) {
            code = "AI_MODEL_" + known.kind(); message = known.getMessage();
        }
        if (exception instanceof BusinessException business) {
            log.warn("AI 解析任务 {} 业务失败（code={}）：{}", id, business.code(), business.getMessage());
        } else {
            log.error("AI 解析任务 {} 失败（code={}）：{}", id, code, message, exception);
        }
        String failureCode = code;
        String failureMessage = message;
        if (!taskQueue.mutate(id, taskOwner.get(), () -> taskMapper.fail(id, failureCode, failureMessage))) return;
        Long userId = taskRow(id).createdBy();
        auditService.failed(userId, "AI_PARSE_FAILED", "AI_PARSE_TASK", id, code + ": " + message);
        emit(id, "task-failed", "failed", 100, message);
        completeEmitters(id);
    }

    /**
     * 保存解析来源摘要和上下文 Hash，主键显式使用 Sequence
     *
     * @param taskId 任务主键
     * @param summary 摘要
     * @param commitId 提交号
     * @param fileId 文件主键
     * @param context 上下文
     * @param userId 用户主键
     */
    private void saveSource(Long taskId, String summary, String commitId, Long fileId, String context, Long userId) {
        if (!taskQueue.mutate(taskId, taskOwner.get(), () ->
                taskMapper.insertSource(taskId, truncate(summary, 1900), commitId, fileId, sha256(context), userId)))
            throw new BusinessException("AI_CANCELLED", "任务已结束或执行权已失效");
    }

    /**
     * 拉取或复用仓库工作区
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
     * 在仓库安全范围内定位组件入口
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
     * 读取仓库当前提交号
     *
     * @param workTree 工作目录
     * @return Git 提交号
     */
    private String commitId(Path workTree) {
        return repositoryWorktreeService.commitId(workTree);
    }

    /**
     * 在用户引导说明后追加数据库里的可选分类，让模型在闭集内给出 categoryName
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
     * 校验请求模型是否已配置并启用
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
     * 查询必须存在的任务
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
     * 将持久化投影转换为任务状态 DTO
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
     * 校验任务创建人访问范围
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
     * 判断任务是否已取消
     *
     * @param id 任务主键
     * @return 判断结果
     */
    private boolean isCancelled(Long id) {
        return Thread.currentThread().isInterrupted() || !taskQueue.owned(id, taskOwner.get());
    }

    /**
     * 发布任务 SSE 事件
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
     * 完成任务的全部 SSE 连接
     *
     * @param id 任务主键
     */
    private void completeEmitters(Long id) {
        eventPublisher.complete(id);
    }

    /**
     * 按 UTF-8 字节上限截断文本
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
     * 计算上下文 SHA-256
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

}
