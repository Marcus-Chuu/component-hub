package com.company.componenthub.repository.application;

import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.repository.dto.RepositoryDtos;
import com.company.componenthub.repository.infrastructure.mapper.RepositoryMapper;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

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
        CredentialsProvider credentials = credentialsProvider(repositoryMapper.findCredentials(repository.systemId()));
        if (Files.exists(target.resolve(".git"))) {
            try (Git git = Git.open(target.toFile())) {
                var status = git.status().call();
                if (!status.getModified().isEmpty() || !status.getChanged().isEmpty()
                        || !status.getAdded().isEmpty() || !status.getRemoved().isEmpty()
                        || !status.getMissing().isEmpty() || !status.getConflicting().isEmpty()) {
                    throw new BusinessException("REPOSITORY_DIRTY", "仓库扫描缓存存在未提交或冲突的已跟踪文件，已停止同步和扫描，避免混用依赖清单与锁文件；"
                            + "请在服务器检查缓存目录 " + target + "，不会自动覆盖或删除修改。");
                }
                git.checkout().setName(branch).call();
                var pull = git.pull().setRemoteBranchName(branch);
                if (credentials != null) pull.setCredentialsProvider(credentials);
                if (!pull.call().isSuccessful()) {
                    throw new BusinessException("REPOSITORY_SYNC", "仓库缓存拉取或合并失败，已停止扫描；请检查所选分支和缓存状态，"
                            + "不能用旧缓存继续生成预览。缓存目录：" + target);
                }
            }
        } else {
            if (Files.exists(target)) deleteDirectory(target);
            var clone = Git.cloneRepository().setURI(repository.repoUrl()).setDirectory(target.toFile()).setBranch(branch);
            if (credentials != null) clone.setCredentialsProvider(credentials);
            clone.call().close();
        }
        return target;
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

    /**
     * description : 构造 JGit 认证凭据；无令牌时返回 null 走匿名/SSH 认证
     *
     * @param credentials 仓库凭据
     * @return JGit 凭据
     */
    private CredentialsProvider credentialsProvider(RepositoryDtos.Credentials credentials) {
        if (credentials == null || credentials.accessToken() == null || credentials.accessToken().isBlank()) {
            return null;
        }
        return new UsernamePasswordCredentialsProvider(
                credentials.username() == null ? "" : credentials.username(), credentials.accessToken());
    }

    /**
     * description : 删除校验后的单个仓库缓存目录
     *
     * @param root 仓库目录
     */
    private void deleteDirectory(Path root) throws IOException {
        try (Stream<Path> stream = Files.walk(root)) {
            for (Path path : stream.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }
}
