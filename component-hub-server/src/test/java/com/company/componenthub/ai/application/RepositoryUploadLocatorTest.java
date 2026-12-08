package com.company.componenthub.ai.application;

import com.company.componenthub.common.error.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RepositoryUploadLocatorTest {
    @TempDir Path root;

    private Path write(String path, String source) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, source, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void resolvesTheCorrectEntryAmongFilesWithTheSameName() throws IOException {
        write("src/Button/index.vue", "<template><button /></template>");
        Path entry = write("src/Card/index.vue", "<template><article /></template>");

        assertThat(RepositoryUploadLocator.locate(root, "index.vue",
                "<template><article /></template>".getBytes(StandardCharsets.UTF_8))).isEqualTo(entry);
    }

    @Test
    void acceptsBomAndDifferentCheckoutLineEndings() throws IOException {
        Path entry = write("src/Widget.vue", "<template>\n<div />\n</template>\n");
        byte[] upload = "\uFEFF<template>\r\n<div />\r\n</template>\r\n".getBytes(StandardCharsets.UTF_8);

        assertThat(RepositoryUploadLocator.locate(root, "C:\\fakepath\\Widget.vue", upload)).isEqualTo(entry);
    }

    @Test
    void doesNotSilentlyChooseTheFirstIdenticalEntry() throws IOException {
        write("src/Button/index.vue", "<template />");
        write("src/Card/index.vue", "<template />");

        assertThatThrownBy(() -> RepositoryUploadLocator.locate(root, "index.vue",
                "<template />".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.code()).isEqualTo("AI_ENTRY_AMBIGUOUS"));
    }

    @Test
    void rejectsLocalChangesThatDoNotMatchTheSelectedBranch() throws IOException {
        write("src/index.vue", "<template>仓库版本</template>");

        assertThatThrownBy(() -> RepositoryUploadLocator.locate(root, "index.vue",
                "<template>本地修改</template>".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(BusinessException.class,
                        exception -> assertThat(exception.code()).isEqualTo("AI_ENTRY_404"));
    }

    @Test
    void excludesDependencyBuildAndGitDirectories() throws IOException {
        write("node_modules/demo/index.vue", "<template />");
        write("dist/index.vue", "<template />");
        write(".git/index.vue", "<template />");
        Path entry = write("src/index.vue", "<template />");

        assertThat(RepositoryUploadLocator.locate(root, "index.vue",
                "<template />".getBytes(StandardCharsets.UTF_8))).isEqualTo(entry);
    }
}
