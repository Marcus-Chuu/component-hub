package com.company.componenthub.ai.application;

import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PreviewInstallInputsSnapshotTest {
    @Test
    void restoresTrackedInputsAndLeavesGitCacheClean(@TempDir Path root) throws Exception {
        Path repository = Files.createDirectory(root.resolve("repo"));
        Path temporary = Files.createDirectory(root.resolve("diagnostics"));
        try (var git = Git.init().setDirectory(repository.toFile()).setInitialBranch("main").call()) {
            Files.writeString(repository.resolve("package.json"), "{\"name\":\"fixture\"}");
            Files.writeString(repository.resolve("yarn.lock"), "source-lock\n");
            commit(git);
            var snapshot = PreviewInstallInputsSnapshot.capture(repository, temporary);
            Files.writeString(repository.resolve("yarn.lock"), "preview-resolved-lock");
            Files.writeString(repository.resolve("pnpm-lock.yaml"), "generated");
            snapshot.restore(repository);
            assertThat(Files.readString(repository.resolve("yarn.lock"))).isEqualTo("source-lock\n");
            assertThat(repository.resolve("pnpm-lock.yaml")).doesNotExist();
            assertThat(git.status().call().isClean()).isTrue();
            assertThat(temporary.resolve("original-install-inputs/generated-yarn.lock")).exists();
        }
    }

    @Test
    void doesNotOverwriteInputsWhenTheRepositoryCommitChanged(@TempDir Path root) throws Exception {
        Path repository = Files.createDirectory(root.resolve("repo"));
        Path temporary = Files.createDirectory(root.resolve("diagnostics"));
        try (var git = Git.init().setDirectory(repository.toFile()).setInitialBranch("main").call()) {
            Files.writeString(repository.resolve("package.json"), "{\"name\":\"fixture\"}");
            Files.writeString(repository.resolve("yarn.lock"), "old-lock");
            commit(git);
            var snapshot = PreviewInstallInputsSnapshot.capture(repository, temporary);
            Files.writeString(repository.resolve("yarn.lock"), "new-commit-lock");
            commit(git);
            assertThatThrownBy(() -> snapshot.restore(repository)).hasMessageContaining("提交发生变化");
            assertThat(Files.readString(repository.resolve("yarn.lock"))).isEqualTo("new-commit-lock");
            assertThat(Files.readString(temporary.resolve("original-install-inputs/yarn.lock"))).isEqualTo("old-lock");
        }
    }

    @Test
    void rejectsChangedFileTypesBeforeRestoringAnyOtherInput(@TempDir Path root) throws Exception {
        Path repository = Files.createDirectory(root.resolve("repo"));
        Path temporary = Files.createDirectory(root.resolve("diagnostics"));
        Files.writeString(repository.resolve("package.json"), "original-manifest");
        var snapshot = PreviewInstallInputsSnapshot.capture(repository, temporary);
        Files.writeString(repository.resolve("package.json"), "modified-manifest");
        Files.createDirectory(repository.resolve("yarn.lock"));
        assertThatThrownBy(() -> snapshot.restore(repository)).hasMessageContaining("普通文件");
        assertThat(Files.readString(repository.resolve("package.json"))).isEqualTo("modified-manifest");
        assertThat(Files.readString(temporary.resolve("original-install-inputs/package.json"))).isEqualTo("original-manifest");
    }

    @Test
    void rejectsOversizedInputWithoutRunningAnInstaller(@TempDir Path root) throws Exception {
        Path repository = Files.createDirectory(root.resolve("repo"));
        Path temporary = Files.createDirectory(root.resolve("diagnostics"));
        Files.writeString(repository.resolve("yarn.lock"), "x".repeat(16 * 1024 * 1024 + 1));
        assertThatThrownBy(() -> PreviewInstallInputsSnapshot.capture(repository, temporary)).hasMessageContaining("超过 16MB");
    }

    private static void commit(Git git) throws Exception {
        git.add().addFilepattern(".").call();
        git.commit().setMessage("fixture update").setAuthor("Test", "test@example.invalid").setCommitter("Test", "test@example.invalid").call();
    }
}
