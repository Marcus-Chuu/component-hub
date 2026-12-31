package com.company.componenthub.repository.application;

import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.repository.dto.RepositoryDtos;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;

import java.util.Locale;

/** 连接检测、克隆和更新共用同一认证规则。错误提示不包含 Git 地址、用户名或令牌。 */
final class RepositoryGitAccess {
    private RepositoryGitAccess() {}

    /** 分支简名及 refs/heads/ 全名均可用于连接检测。 */
    static String branchRef(String branch) {
        return branch.startsWith(Constants.R_HEADS) ? branch : Constants.R_HEADS + branch;
    }

    static CredentialsProvider provider(String url, RepositoryDtos.Credentials credentials) {
        if (credentials == null || credentials.accessToken() == null || credentials.accessToken().isBlank()) {
            return null;
        }
        String username = credentials.username() == null ? "" : credentials.username().strip();
        // GitLab 等服务要求 HTTP Basic 用户名非空。显式填写的账号始终优先。
        if (username.isEmpty() && isHttp(url)) username = "oauth2";
        return new UsernamePasswordCredentialsProvider(username, credentials.accessToken().strip());
    }

    static BusinessException failure(String url, CredentialsProvider provider, Exception exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            String message = String.valueOf(cause.getMessage()).toLowerCase(Locale.ROOT);
            if (message.contains("not authorized") || message.contains("authentication failed")
                    || message.contains("authentication is required") || message.contains("not permitted")
                    || message.contains("forbidden") || message.contains("auth fail")
                    || message.contains("401 unauthorized")) {
                String tip = !isHttp(url) ? "请检查服务器的 Git 认证配置和仓库读取权限。"
                        : provider == null ? "当前未配置访问令牌。请在系统仓库配置填写 Git 用户名和具有仓库读取权限的令牌，保存后检测连接。"
                        : "请在系统仓库配置核对 Git 用户名、令牌有效期和该仓库的读取权限，保存后检测连接。";
                return new BusinessException("REPOSITORY_AUTH", "Git 认证或授权失败。" + tip);
            }
        }
        return new BusinessException("REPOSITORY_TRANSPORT", "Git 远程仓库不可访问，请检查仓库地址、网络、证书和访问权限。");
    }

    private static boolean isHttp(String url) {
        return url.startsWith("http://") || url.startsWith("https://");
    }
}
