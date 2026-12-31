package com.company.componenthub.repository.application;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.repository.dto.RepositoryDtos;
import com.company.componenthub.repository.infrastructure.mapper.RepositoryMapper;
import com.sun.net.httpserver.HttpServer;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.CredentialItem;
import org.eclipse.jgit.transport.URIish;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RepositoryGitAccessTest {
    @Test
    void usesStoredNameBeforeTokenOnlyHttpDefault() throws Exception {
        String url = "https://example.invalid/project.git";
        assertThat(RepositoryGitAccess.provider(url, null)).isNull();
        for (String name : List.of("", " reader ")) {
            var provider = RepositoryGitAccess.provider(url, new RepositoryDtos.Credentials(name, " sample-token "));
            var user = new CredentialItem.Username();
            var password = new CredentialItem.Password();
            assertThat(provider.get(new URIish(url), user, password)).isTrue();
            assertThat(user.getValue()).isEqualTo(name.isEmpty() ? "oauth2" : "reader");
            assertThat(password.getValue()).isEqualTo("sample-token".toCharArray());
        }
    }

    @Test
    void checksTheConfiguredBranchNotJustRepositoryExistence(@TempDir Path root) throws Exception {
        var mapper = mock(RepositoryMapper.class);
        var current = mock(CurrentUser.class);
        when(current.required()).thenReturn(new CurrentUser.UserIdentity(1L, "admin", "admin", 1L, List.of("ADMIN")));
        var service = new RepositoryService(mapper, current, mock(AuditService.class), true);
        try (var git = Git.init().setInitialBranch("main").setDirectory(root.toFile()).call()) {
            git.commit().setAllowEmpty(true).setMessage("initial")
                    .setAuthor("test", "test@example.invalid").setCommitter("test", "test@example.invalid").call();
            String url = root.toUri().toString();
            for (String branch : List.of("main", "refs/heads/main", "missing")) {
                var item = new RepositoryDtos.RepositoryItem(2L, 1L, "X", "X", 1L, url, branch, "", true, "", 1, "", false);
                when(mapper.findById(2L)).thenReturn(item);
                assertThat(service.check(2L).available()).isEqualTo(!branch.equals("missing"));
            }
        }
    }

    @Test
    void reportsDeniedAccessConsistentlyForCheckAndClone(@TempDir Path root) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("WWW-Authenticate", "Basic realm=fixture");
                exchange.sendResponseHeaders(401, -1);
            }
        });
        server.start();
        try {
            var mapper = mock(RepositoryMapper.class);
            var current = mock(CurrentUser.class);
            when(current.required()).thenReturn(new CurrentUser.UserIdentity(1L, "admin", "admin", 1L, List.of("ADMIN")));
            var service = new RepositoryService(mapper, current, mock(AuditService.class), false);
            var checkout = new RepositoryWorktreeService(root.toString(), mapper);
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/private-project.git";
            var item = new RepositoryDtos.RepositoryItem(2L, 1L, "X", "X", 1L, url, "main", "", true, "", 1, "reader", true);
            when(mapper.findById(2L)).thenReturn(item);
            assertThat(service.check(2L).message()).contains("未配置访问令牌");
            when(mapper.findCredentials(1L)).thenReturn(new RepositoryDtos.Credentials("reader", "sample-token"));
            var denied = service.check(2L);
            assertThat(denied.available()).isFalse();
            assertThat(denied.message()).contains("令牌有效期").doesNotContain("reader", "sample-token", "private-project");
            assertThatThrownBy(() -> checkout.checkout(item, "main")).isInstanceOf(BusinessException.class)
                    .hasMessage(denied.message());
        } finally {
            server.stop(0);
        }
    }
}
