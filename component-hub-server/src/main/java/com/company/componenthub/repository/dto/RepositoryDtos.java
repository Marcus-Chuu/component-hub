package com.company.componenthub.repository.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * description : 系统仓库配置请求与响应 DTO 集合
 */
public final class RepositoryDtos {
    private RepositoryDtos() {
    }

    /**
     * description : 仓库配置详情
     *
     * @param id 仓库主键
     * @param systemId 系统主键
     * @param systemCode 系统编码
     * @param systemName 系统名称
     * @param departmentId 部门主键
     * @param repoUrl 仓库地址
     * @param defaultBranch 默认分支
     * @param pathAliases 路径别名
     * @param enabled 启用标识
     * @param remark 备注
     * @param versionLock 乐观锁版本
     */
    public record RepositoryItem(Long id, Long systemId, String systemCode, String systemName, Long departmentId,
                                 String repoUrl, String defaultBranch, String pathAliases, boolean enabled,
                                 String remark, Integer versionLock, String username, boolean hasAccessToken) {
    }

    /**
     * description : 仓库保存请求
     *
     * @param systemId 系统主键
     * @param repoUrl 仓库地址
     * @param defaultBranch 默认分支
     * @param pathAliases 路径别名
     * @param enabled 启用标识
     * @param remark 备注
     * @param versionLock 乐观锁版本
     */
    public record SaveRequest(@NotNull Long systemId, @NotBlank @Size(max = 1000) String repoUrl,
                              @NotBlank @Size(max = 255) String defaultBranch,
                              @Size(max = 2000) String pathAliases, boolean enabled,
                              @Size(max = 1000) String remark, Integer versionLock,
                              @Size(max = 128) String username, @Size(max = 500) String accessToken) {
    }

    /**
     * description : 仓库连接检测结果
     *
     * @param available 是否可用
     * @param message 提示信息
     * @param branch 分支
     */
    public record CheckResult(boolean available, String message, String branch) {
    }

    /**
     * description : 仓库认证凭据（仅服务端内部使用，不回传给前端）
     *
     * @param username 用户名
     * @param accessToken 访问令牌
     */
    public record Credentials(String username, String accessToken) {
    }
}
