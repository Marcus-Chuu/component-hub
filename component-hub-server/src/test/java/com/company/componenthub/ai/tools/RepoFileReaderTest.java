package com.company.componenthub.ai.tools;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class RepoFileReaderTest {
    @TempDir
    Path tempDir;

    @AfterEach
    void cleanUp() {
        RepoFileReader.unbind();
    }

    @Test
    void readsFileInsideRepository() throws Exception {
        Path component = Files.createDirectories(tempDir.resolve("src/components/Button"));
        Files.writeString(component.resolve("types.ts"), "export interface ButtonProps {}\n");
        RepoFileReader.bind(tempDir);

        String result = new RepoFileReader().readFile("src/components/Button/types.ts");

        assertThat(result).contains("--- src/components/Button/types.ts ---");
        assertThat(result).contains("export interface ButtonProps");
    }

    @Test
    void listsDirectory() throws Exception {
        Path button = Files.createDirectories(tempDir.resolve("src/components/Button"));
        Files.writeString(button.resolve("index.vue"), "<template></template>");
        Files.writeString(button.resolve("types.ts"), "export type X = string");
        RepoFileReader.bind(tempDir);

        String result = new RepoFileReader().listDirectory("src/components/Button");

        assertThat(result).contains("index.vue");
        assertThat(result).contains("types.ts");
    }

    @Test
    void rejectsPathTraversal() throws Exception {
        Files.createDirectories(tempDir);
        RepoFileReader.bind(tempDir);

        String result = new RepoFileReader().readFile("../secret.txt");

        assertThat(result).contains("非法路径");
    }

    @Test
    void reportsWhenNoRepositoryBound() {
        RepoFileReader.unbind();

        String result = new RepoFileReader().readFile("src/index.vue");

        assertThat(result).contains("没有可读取的仓库");
    }

    @Test
    void reportsMissingFile() throws Exception {
        RepoFileReader.bind(tempDir);

        String result = new RepoFileReader().readFile("src/missing.vue");

        assertThat(result).contains("文件不存在");
    }

    @Test
    void blocksSensitiveAndBinaryFiles() throws Exception {
        Files.writeString(tempDir.resolve(".env"), "SECRET=1");
        Files.write(tempDir.resolve("secret.key"), new byte[]{1, 2, 3});
        RepoFileReader.bind(tempDir);

        assertThat(new RepoFileReader().readFile(".env")).contains("不是可读取的文本类型");
        assertThat(new RepoFileReader().readFile("secret.key")).contains("不是可读取的文本类型");
    }

    @Test
    void scansRepositoryAndFiltersIrrelevantFiles() throws Exception {
        Path button = Files.createDirectories(tempDir.resolve("src/components/Button"));
        Files.writeString(button.resolve("index.vue"), "<template></template>");
        Files.writeString(button.resolve("types.ts"), "export type X = string");
        Files.writeString(button.resolve("package.json"), "{}");
        Files.writeString(button.resolve(".gitignore"), "node_modules");
        Path nodeModules = Files.createDirectories(tempDir.resolve("node_modules/pkg"));
        Files.writeString(nodeModules.resolve("index.js"), "x");
        RepoFileReader.bind(tempDir);

        String result = new RepoFileReader().scanRepoFiles("", null);

        assertThat(result).contains("src/components/Button/index.vue");
        assertThat(result).contains("src/components/Button/types.ts");
        assertThat(result).doesNotContain("package.json");
        assertThat(result).doesNotContain(".gitignore");
        assertThat(result).doesNotContain("node_modules");
    }
}
