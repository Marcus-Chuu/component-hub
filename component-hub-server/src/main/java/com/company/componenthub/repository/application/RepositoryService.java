package com.company.componenthub.repository.application;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.repository.dto.RepositoryDtos;
import com.company.componenthub.repository.infrastructure.mapper.RepositoryMapper;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.api.errors.TransportException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * description : 系统仓库应用服务，负责仓库配置、权限校验和连通性检测
 */
@Service
public class RepositoryService {
    /**
     * 仓库数据访问
     */
    private final RepositoryMapper repositoryMapper;

    /**
     * 当前用户
     */
    private final CurrentUser currentUser;

    /**
     * 审计服务
     */
    private final AuditService auditService;

    /**
     * 是否允许本地文件仓库
     */
    private final boolean allowLocalFileRepositories;

    /**
     * description : 创建系统仓库应用服务
     *
     * @param repositoryMapper 仓库数据访问接口
     * @param currentUser 当前登录用户组件
     * @param auditService 审计服务
     * @param allowLocalFileRepositories 是否允许 file 协议仓库
     */
    public RepositoryService(RepositoryMapper repositoryMapper,
                             CurrentUser currentUser,
                             AuditService auditService,
                             @Value("${component-hub.git.allow-local-file-repositories:false}")
                             boolean allowLocalFileRepositories) {
        this.repositoryMapper = repositoryMapper;
        this.currentUser = currentUser;
        this.auditService = auditService;
        this.allowLocalFileRepositories = allowLocalFileRepositories;
    }

    /**
     * description : 查询当前用户有权访问的仓库配置
     *
     * @return 仓库配置列表
     */
    @Transactional(readOnly = true)
    public List<RepositoryDtos.RepositoryItem> list() {
        CurrentUser.UserIdentity user = currentUser.required();
        return repositoryMapper.findAll(user.admin(), user.departmentId());
    }

    /**
     * description : 查询全部启用仓库，供系统自动草稿任务使用
     *
     * @return 启用仓库列表
     */
    @Transactional(readOnly = true)
    public List<RepositoryDtos.RepositoryItem> enabledRepositories() {
        return repositoryMapper.findEnabled();
    }

    /**
     * description : 根据业务系统查询仓库配置并校验访问范围
     *
     * @param systemId 系统主键
     * @return 仓库配置
     */
    @Transactional(readOnly = true)
    public RepositoryDtos.RepositoryItem findBySystem(Long systemId) {
        CurrentUser.UserIdentity user = currentUser.required();
        RepositoryDtos.RepositoryItem item = repositoryMapper.findBySystemId(systemId);
        if (item == null) {
            throw new BusinessException("REPOSITORY_404", "该系统尚未配置仓库");
        }
        assertScope(user, item.departmentId());
        if (repositoryMapper.findSystemDepartment(systemId) == null) {
            throw new BusinessException("REPOSITORY_DISABLED", "所属系统或部门已停用，请先检查基础选项配置");
        }
        return item;
    }

    /** Validate a selected system even when parsing a single uploaded file without a repository. */
    @Transactional(readOnly = true)
    public void assertEnabledSystemScope(Long systemId) {
        if (systemId == null) return;
        assertScope(currentUser.required(), systemDepartment(systemId));
    }

    /**
     * description : 新增系统仓库配置
     *
     * @param request 仓库保存参数
     * @return 新增后的仓库配置
     */
    @Transactional
    public RepositoryDtos.RepositoryItem create(RepositoryDtos.SaveRequest request) {
        CurrentUser.UserIdentity user = currentUser.required();
        Long departmentId = systemDepartment(request.systemId());
        assertScope(user, departmentId);
        String repoUrl = normalizeAndValidateUrl(request.repoUrl());
        String branch = request.defaultBranch().trim();
        RepositoryDtos.SaveRequest normalized = normalizeCredentials(request);
        Long id = repositoryMapper.nextId();
        try {
            repositoryMapper.insert(id, normalized, repoUrl, branch, flag(normalized.enabled()), user.id());
        } catch (DuplicateKeyException exception) {
            throw new BusinessException("REPOSITORY_409", "该系统已经配置仓库");
        }
        RepositoryDtos.RepositoryItem result = findBySystem(request.systemId());
        auditService.success(user.id(), "REPOSITORY_CREATE", "SYSTEM_REPOSITORY", result.id(), result.systemCode());
        return result;
    }

    /**
     * description : 使用乐观锁更新系统仓库配置
     *
     * @param id 仓库配置主键
     * @param request 仓库保存参数
     * @return 更新后的仓库配置
     */
    @Transactional
    public RepositoryDtos.RepositoryItem update(Long id, RepositoryDtos.SaveRequest request) {
        CurrentUser.UserIdentity user = currentUser.required();
        RepositoryDtos.RepositoryItem current = findRequired(id);
        assertScope(user, current.departmentId());
        Long departmentId = systemDepartment(request.systemId());
        assertScope(user, departmentId);
        String repoUrl = normalizeAndValidateUrl(request.repoUrl());
        RepositoryDtos.SaveRequest normalized = normalizeCredentials(request);
        int version = request.versionLock() == null ? current.versionLock() : request.versionLock();
        int changed;
        try {
            changed = repositoryMapper.update(id, normalized, repoUrl, normalized.defaultBranch().trim(),
                    flag(normalized.enabled()), user.id(), version);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException("REPOSITORY_409", "该系统已经配置仓库");
        }
        if (changed == 0) {
            throw new BusinessException("REPOSITORY_409", "仓库配置已被其他人修改，请刷新后重试");
        }
        RepositoryDtos.RepositoryItem result = findRequired(id);
        auditService.success(user.id(), "REPOSITORY_UPDATE", "SYSTEM_REPOSITORY", id, result.systemCode());
        return result;
    }

    /**
     * description : 使用 JGit 检测仓库地址和默认分支是否可访问
     *
     * @param id 仓库配置主键
     * @return 连通性检测结果
     */
    public RepositoryDtos.CheckResult check(Long id) {
        CurrentUser.UserIdentity user = currentUser.required();
        RepositoryDtos.RepositoryItem item = findRequired(id);
        assertScope(user, item.departmentId());
        CredentialsProvider provider = null;
        try {
            if (item.repoUrl().startsWith("file:")) {
                return checkLocalRepository(item);
            }
            provider = RepositoryGitAccess.provider(item.repoUrl(), repositoryMapper.findCredentials(item.systemId()));
            var heads = Git.lsRemoteRepository().setRemote(item.repoUrl()).setHeads(true).setTimeout(10)
                    .setCredentialsProvider(provider).call();
            boolean found = heads.stream().anyMatch(ref -> ref.getName().equals(RepositoryGitAccess.branchRef(item.defaultBranch())));
            return new RepositoryDtos.CheckResult(found, found ? "仓库连接成功，默认分支可访问" : "仓库可访问，但未找到默认分支，请核对分支名称",
                    item.defaultBranch());
        } catch (TransportException exception) {
            return new RepositoryDtos.CheckResult(false, RepositoryGitAccess.failure(item.repoUrl(), provider, exception).getMessage(),
                    item.defaultBranch());
        } catch (BusinessException exception) {
            throw exception;
        } catch (Exception exception) {
            return new RepositoryDtos.CheckResult(false, "仓库不可访问，请检查地址、网络和凭据", item.defaultBranch());
        }
    }

    /**
     * description : 检测本地 file 协议仓库
     *
     * @param item 仓库配置
     * @return 检测结果
     */
    private RepositoryDtos.CheckResult checkLocalRepository(RepositoryDtos.RepositoryItem item) throws Exception {
        if (!allowLocalFileRepositories) {
            throw new BusinessException("REPOSITORY_URL", "当前环境禁止本地文件仓库");
        }
        Path path = Path.of(URI.create(item.repoUrl()));
        try (Repository repository = new FileRepositoryBuilder().findGitDir(path.toFile()).build()) {
            if (repository.getObjectDatabase().exists()) {
                if (repository.exactRef(RepositoryGitAccess.branchRef(item.defaultBranch())) == null) {
                    return new RepositoryDtos.CheckResult(false, "本地仓库未找到默认分支，请核对分支名称", item.defaultBranch());
                }
                return new RepositoryDtos.CheckResult(true, "本地 Git 仓库可用", item.defaultBranch());
            }
        }
        return new RepositoryDtos.CheckResult(false, "目录不是有效的 Git 仓库", item.defaultBranch());
    }

    /**
     * description : 按主键查询仓库配置，不存在时抛出业务异常
     *
     * @param id 仓库主键
     * @return 仓库配置
     */
    private RepositoryDtos.RepositoryItem findRequired(Long id) {
        RepositoryDtos.RepositoryItem item = repositoryMapper.findById(id);
        if (item == null) {
            throw new BusinessException("REPOSITORY_404", "仓库配置不存在");
        }
        return item;
    }

    /**
     * description : 查询启用系统所属部门
     *
     * @param systemId 系统主键
     * @return 部门主键
     */
    private Long systemDepartment(Long systemId) {
        Long departmentId = repositoryMapper.findSystemDepartment(systemId);
        if (departmentId == null) {
            throw new BusinessException("SYSTEM_404", "所属系统不存在或已停用");
        }
        return departmentId;
    }

    /**
     * description : 校验用户能否维护目标部门仓库
     *
     * @param user 当前用户
     * @param departmentId 目标部门
     */
    private void assertScope(CurrentUser.UserIdentity user, Long departmentId) {
        if (!user.admin() && !Objects.equals(user.departmentId(), departmentId)) {
            throw new BusinessException("AUTH_403", "不能维护其他部门的仓库");
        }
    }

    /**
     * description : 标准化并校验仓库 URL 协议
     *
     * @param value 原始仓库地址
     * @return 标准化地址
     */
    private String normalizeAndValidateUrl(String value) {
        String url = value.trim();
        boolean local = url.startsWith("file:");
        boolean remote = url.startsWith("https://") || url.startsWith("http://")
                || url.startsWith("ssh://") || url.startsWith("git@");
        if ((!local && !remote) || (local && !allowLocalFileRepositories)) {
            throw new BusinessException("REPOSITORY_URL", "仓库地址格式不正确或当前环境不允许该协议");
        }
        return url;
    }

    /**
     * description : 标准化凭据字段，空白按 null 处理
     *
     * @param request 原始请求
     * @return 标准化请求
     */
    private RepositoryDtos.SaveRequest normalizeCredentials(RepositoryDtos.SaveRequest request) {
        String username = trimToNull(request.username());
        String accessToken = trimToNull(request.accessToken());
        return new RepositoryDtos.SaveRequest(request.systemId(), request.repoUrl(), request.defaultBranch(),
                request.pathAliases(), request.enabled(), request.remark(), request.versionLock(), username, accessToken);
    }

    /**
     * description : 空白字符串归一为 null
     *
     * @param value 原始值
     * @return 归一化值
     */
    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /**
     * description : 将布尔值转换为 Oracle NUMBER 标识
     *
     * @param value 布尔值
     * @return 1 或 0
     */
    private int flag(boolean value) {
        return value ? 1 : 0;
    }
}
