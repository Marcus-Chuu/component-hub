package com.company.componenthub.repository.application;

import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.repository.dto.RepositoryDtos;
import com.company.componenthub.repository.infrastructure.mapper.RepositoryMapper;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class RepositoryWorktreeServiceTest {
    private RepositoryDtos.RepositoryItem repository(Path source) {
        return new RepositoryDtos.RepositoryItem(1L, 1L, "TEST", "Test", 1L, source.toUri().toString(), "main", "", true, "", 0, "", false);
    }

    private Git source(Path directory) throws Exception {
        Files.createDirectories(directory);
        var git = Git.init().setDirectory(directory.toFile()).setInitialBranch("main").call();
        Files.writeString(directory.resolve("package.json"), "{\"name\":\"fixture\"}");
        Files.writeString(directory.resolve("yarn.lock"), "initial\n");
        Files.writeString(directory.resolve(".gitignore"), "node_modules/\n");
        git.add().addFilepattern(".").call();
        git.commit().setMessage("initial").setAuthor("Test", "test@example.invalid").setCommitter("Test", "test@example.invalid").call();
        return git;
    }

    private void commit(Git git, String text) throws Exception {
        Files.writeString(git.getRepository().getWorkTree().toPath().resolve("yarn.lock"), text);
        git.add().addFilepattern("yarn.lock").call();
        git.commit().setMessage("lock update").setAuthor("Test", "test@example.invalid").setCommitter("Test", "test@example.invalid").call();
    }

    @Test
    void updatesCleanCacheAndAllowsIgnoredInstallationArtifacts(@TempDir Path root) throws Exception {
        Path remote = root.resolve("source");
        try (var git = source(remote)) {
            var service = new RepositoryWorktreeService(root.resolve("cache").toString(), mock(RepositoryMapper.class));
            Path work = service.checkout(repository(remote), "main");
            Files.createDirectories(work.resolve("node_modules"));
            Files.writeString(work.resolve("node_modules/.component-hub-install"), "fixture-cache");
            commit(git, "remote lock update\n");
            assertThat(service.checkout(repository(remote), "main")).isEqualTo(work);
            assertThat(Files.readString(work.resolve("yarn.lock")).replace("\r\n", "\n")).isEqualTo("remote lock update\n");
            assertThat(service.commitId(work)).isEqualTo(git.getRepository().resolve("HEAD").name());
        }
    }

    @Test
    void rejectsDirtyCacheWithoutOverwritingTrackedFiles(@TempDir Path root) throws Exception {
        Path remote = root.resolve("source");
        try (var git = source(remote)) {
            var service = new RepositoryWorktreeService(root.resolve("cache").toString(), mock(RepositoryMapper.class));
            Path work = service.checkout(repository(remote), "main");
            Files.writeString(work.resolve("package.json"), "{\"name\":\"locally-modified\"}");
            assertThatThrownBy(() -> service.checkout(repository(remote), "main")).isInstanceOf(BusinessException.class).hasMessageContaining("未提交").hasMessageContaining("package.json");
            assertThat(Files.readString(work.resolve("package.json"))).contains("locally-modified");
            assertThat(Files.readString(remote.resolve("package.json"))).contains("fixture");
        }
    }

    @Test
    void refusesToSendCredentialsToAnOldOrigin(@TempDir Path root) throws Exception {
        Path remote = root.resolve("initial");
        try (var git = source(remote)) {
            var service = new RepositoryWorktreeService(root.resolve("cache").toString(), mock(RepositoryMapper.class));
            Path work = service.checkout(repository(remote), "main");
            assertThatThrownBy(() -> service.checkout(repository(root.resolve("replacement")), "main"))
                    .isInstanceOf(BusinessException.class).hasMessageContaining("远程地址");
            assertThat(service.commitId(work)).isEqualTo(git.getRepository().resolve("HEAD").name());
        }
    }

    @Test
    void rejectsUnsuccessfulPullRatherThanScanningConflictedCache(@TempDir Path root) throws Exception {
        Path remote = root.resolve("source");
        try (var git = source(remote)) {
            var service = new RepositoryWorktreeService(root.resolve("cache").toString(), mock(RepositoryMapper.class));
            Path work = service.checkout(repository(remote), "main");
            try (var cached = Git.open(work.toFile())) { commit(cached, "local commit\n"); }
            commit(git, "different remote commit\n");
            assertThatThrownBy(() -> service.checkout(repository(remote), "main")).isInstanceOf(BusinessException.class).hasMessageContaining("拉取或合并失败");
            assertThat(Files.readString(remote.resolve("yarn.lock"))).isEqualTo("different remote commit\n");
        }
    }
}
