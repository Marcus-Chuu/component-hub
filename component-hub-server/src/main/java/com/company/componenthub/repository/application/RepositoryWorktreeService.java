package com.company.componenthub.repository.application;

import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.repository.dto.RepositoryDtos;
import com.company.componenthub.repository.infrastructure.mapper.RepositoryMapper;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.api.MergeCommand;
import org.eclipse.jgit.lib.Constants;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;

/**
 * 维护 JGit 仓库缓存目录，供手动 AI 解析任务和自动草稿定时任务共用
 */
@Service
public class RepositoryWorktreeService {
    /**
     * 仓库缓存根目录
     */
    private final Path repositoryCache;

    /**
     * 仓库数据访问
     */
    private final RepositoryMapper repositoryMapper;

    /**
     * description : 创建仓库工作区服务
     *
     * @param repositoryCache 仓库缓存根目录
     * @param repositoryMapper 仓库数据访问
     */
    public RepositoryWorktreeService(@Value("${component-hub.storage.repository-cache-dir}") String repositoryCache,
                                     RepositoryMapper repositoryMapper) {
        this.repositoryCache = Path.of(repositoryCache).toAbsolutePath().normalize();
        this.repositoryMapper = repositoryMapper;
    }

    /**
     * description : 克隆或更新仓库并切换目标分支
     *
     * @param repository 仓库配置
     * @param requestedBranch 请求分支
     * @return 工作目录
     */
    public Path checkout(RepositoryDtos.RepositoryItem repository, String requestedBranch) throws Exception {
        Files.createDirectories(repositoryCache);
        Path target = repositoryCache.resolve("system-" + repository.systemId()).normalize();
        if (!target.startsWith(repositoryCache)) throw new BusinessException("REPOSITORY_PATH", "仓库缓存路径不安全");
        String branch = requestedBranch == null || requestedBranch.isBlank() ? repository.defaultBranch() : requestedBranch;
        CredentialsProvider credentials = RepositoryGitAccess.provider(repository.repoUrl(),
                repositoryMapper.findCredentials(repository.systemId()));
        try {
            if (Files.exists(target.resolve(".git"))) {
                update(target, repository.repoUrl(), branch, credentials);
            } else {
                // 由 JGit 拒绝非空目录，不删除残留的文件或其他进程的工作区。
                var clone = Git.cloneRepository().setURI(repository.repoUrl()).setDirectory(target.toFile()).setBranch(branch);
                if (credentials != null) clone.setCredentialsProvider(credentials);
                clone.call().close();
            }
            return target;
        } catch (TransportException exception) {
            throw RepositoryGitAccess.failure(repository.repoUrl(), credentials, exception);
        }
    }

    /** 仅更新与当前配置对应的干净缓存。保留冲突现场，避免向旧地址发送新凭据。 */
    private void update(Path target, String url, String branch, CredentialsProvider credentials) throws Exception {
        try (Git git = Git.open(target.toFile())) {
            String origin = git.getRepository().getConfig().getString("remote", Constants.DEFAULT_REMOTE_NAME, "url");
            if (!url.equals(origin)) {
                throw new BusinessException("REPOSITORY_ORIGIN", "缓存远程地址与当前仓库配置不一致。请核对配置，"
                        + "暂停扫描并备份移走缓存目录后重试：" + target);
            }
            var status = git.status().call();
            var changes = status.getUncommittedChanges();
            if (!changes.isEmpty()) {
                String files = changes.stream().sorted().limit(3)
                        .map(path -> path.replaceAll("\\p{Cntrl}", "?")).collect(Collectors.joining("、"));
                throw new BusinessException("REPOSITORY_DIRTY", "仓库扫描缓存存在未提交或冲突的已跟踪文件（" + files
                        + "）。请检查改动，暂停扫描并备份移走缓存目录后重试：" + target);
            }
            git.checkout().setName(branch).call();
            var pull = git.pull().setRemote(Constants.DEFAULT_REMOTE_NAME).setRemoteBranchName(branch)
                    .setFastForward(MergeCommand.FastForwardMode.FF_ONLY);
            if (credentials != null) pull.setCredentialsProvider(credentials);
            if (!pull.call().isSuccessful()) {
                throw new BusinessException("REPOSITORY_SYNC", "仓库缓存拉取或合并失败，已停止扫描。请检查分支和缓存状态：" + target);
            }
        }
    }

    /**
     * description : 查询工作区当前提交号
     *
     * @param workTree 工作目录
     * @return 提交号
     */
    public String commitId(Path workTree) {
        try (Git git = Git.open(workTree.toFile())) {
            return git.getRepository().resolve("HEAD").name();
        } catch (Exception ignored) {
            return null;
        }
    }

}
