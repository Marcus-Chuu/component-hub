package com.company.componenthub.ai.application;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RepositoryImportGraphTest {
    /**
     * description : 写出仓库文件
     *
     * @param root 仓库根目录
     * @param relative 相对路径
     * @param content 文件内容
     * @throws IOException 写入失败
     */
    private static void write(Path root, String relative, String content) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    @Test
    void followsImportsOutsideTheEntryDirectory(@TempDir Path root) throws IOException {
        write(root, "package.json", "{\"name\":\"demo\"}");
        write(root, "src/components/Button/index.vue", """
                <script setup lang="ts">
                import { useClick } from '../../hooks/useClick'
                import type { ButtonProps } from '../../types/button'
                import './index.scss'
                import Icon from '../../assets/icon.svg'
                import dayjs from 'dayjs'
                </script>
                <template><button>按钮</button></template>
                """);
        write(root, "src/hooks/useClick.ts", "export const useClick = () => undefined;\n");
        write(root, "src/types/button.ts", "export interface ButtonProps { label: string }\n");
        write(root, "src/components/Button/index.scss", ".button { color: red; }\n");
        write(root, "src/assets/icon.svg", "<svg />");
        write(root, "src/unrelated/Old.vue", "<template><div>无关组件</div></template>");

        var result = RepositoryImportGraph.resolve(root, root.resolve("src/components/Button/index.vue"), 2 * 1024 * 1024);

        assertThat(result.packagedFiles()).containsExactly(
                "src/components/Button/index.vue",
                "src/hooks/useClick.ts",
                "src/types/button.ts",
                "src/components/Button/index.scss");
        assertThat(result.context()).contains("--- src/hooks/useClick.ts ---");
        assertThat(result.context()).doesNotContain("无关组件");
        assertThat(result.packagedFiles()).noneMatch(name -> name.endsWith(".svg"));
    }

    @Test
    void resolvesAliasesFromTsconfigAndBundlerConfig(@TempDir Path root) throws IOException {
        write(root, "tsconfig.json", """
                {
                  // 允许注释
                  "compilerOptions": {
                    "paths": { "@/*": ["src/*"], "@shared/*": ["packages/shared/src/*"], }
                  }
                }
                """);
        write(root, "vite.config.ts", """
                import { resolve } from 'node:path'
                export default { resolve: { alias: { '@ui': resolve(__dirname, 'packages/ui/src'), '~': 'src' } } }
                """);
        write(root, "src/components/Card/index.vue", """
                <script setup>
                import { format } from '@/utils/format'
                import { Card } from '@ui/Card'
                import { shared } from '@shared/shared'
                </script>
                <template><div><Card /></div></template>
                """);
        write(root, "src/utils/format.ts", "export const format = (value) => value;\n");
        write(root, "packages/ui/src/Card.ts", "export const Card = {};\n");
        write(root, "packages/shared/src/shared.ts", "export const shared = 1;\n");

        Map<String, String> aliases = RepositoryImportGraph.aliases(root);
        assertThat(aliases).containsEntry("@/", "src/").containsEntry("@shared/", "packages/shared/src/");

        var result = RepositoryImportGraph.resolve(root, root.resolve("src/components/Card/index.vue"), 2 * 1024 * 1024);

        assertThat(result.packagedFiles()).contains("src/utils/format.ts", "packages/ui/src/Card.ts", "packages/shared/src/shared.ts");
    }

    @Test
    void ignoresExternalPackagesAndAssets(@TempDir Path root) throws IOException {
        write(root, "src/Chart.vue", """
                <script setup>
                import * as echarts from 'echarts/core'
                import logo from './logo.png?url'
                import data from './chart.json'
                </script>
                <template><div /></template>
                """);
        write(root, "src/logo.png", "binary");
        write(root, "src/chart.json", "{\"series\":[]}");

        var result = RepositoryImportGraph.resolve(root, root.resolve("src/Chart.vue"), 2 * 1024 * 1024);

        assertThat(result.packagedFiles()).containsExactly("src/Chart.vue", "src/chart.json");
    }

    @Test
    void stopsAtFileCountLimitAndReportsSkipped(@TempDir Path root) throws IOException {
        StringBuilder entry = new StringBuilder("<script setup>\n");
        for (int index = 0; index < 40; index++) {
            write(root, "src/parts/Part" + index + ".ts", "export const part" + index + " = " + index + ";\n");
            entry.append("import { part").append(index).append(" } from './parts/Part").append(index).append("'\n");
        }
        entry.append("</script>\n<template><div /></template>");
        write(root, "src/Hub.vue", entry.toString());

        var result = RepositoryImportGraph.resolve(root, root.resolve("src/Hub.vue"), 2 * 1024 * 1024);

        assertThat(result.packagedFiles()).hasSize(30);
        assertThat(result.packagedFiles().getFirst()).isEqualTo("src/Hub.vue");
        assertThat(result.skipped()).anyMatch(item -> item.contains("文件上限"));
    }

    @Test
    void skipsOversizedFilesAndNeverEscapesTheRepository(@TempDir Path root) throws IOException {
        write(root, "src/Big.vue", """
                <script setup>
                import './huge.ts'
                import '../../outside.ts'
                </script>
                <template><div /></template>
                """);
        write(root, "src/huge.ts", "x".repeat(300 * 1024));
        write(root, "outside.ts", "export const outside = true;\n");

        var result = RepositoryImportGraph.resolve(root, root.resolve("src/Big.vue"), 2 * 1024 * 1024);

        assertThat(result.packagedFiles()).containsExactly("src/Big.vue");
        assertThat(result.skipped()).anyMatch(item -> item.contains("256KB"));
    }

    @Test
    void classifiesSpecifiers(@TempDir Path root) {
        assertThat(RepositoryImportGraph.isExternalSpecifier("dayjs")).isTrue();
        assertThat(RepositoryImportGraph.isExternalSpecifier("./types")).isFalse();
        assertThat(RepositoryImportGraph.isExternalSpecifier("@/utils/x")).isFalse();
        assertThat(RepositoryImportGraph.isAssetSpecifier("./logo.svg")).isTrue();
        assertThat(RepositoryImportGraph.isAssetSpecifier("./index.scss")).isFalse();
        assertThat(RepositoryImportGraph.packageName("@scope/pkg/sub")).isEqualTo("@scope/pkg");
        assertThat(RepositoryImportGraph.packageName("lodash-es/debounce")).isEqualTo("lodash-es");
    }

    @Test
    void parsesRepositoryConfiguredAliases() {
        assertThat(RepositoryImportGraph.configuredAliasPairs("@=src, ~=src/components"))
                .containsEntry("@/", "src/")
                .containsEntry("~/", "src/components/");
        assertThat(RepositoryImportGraph.configuredAliasPairs("@/*=src/*;@nimbus-ui=packages/nimbus-ui/src"))
                .containsEntry("@/", "src/")
                .containsEntry("@nimbus-ui/", "packages/nimbus-ui/src/");
        assertThat(RepositoryImportGraph.configuredAliasPairs("坏配置,@=./src/")).containsEntry("@/", "src/");
        assertThat(RepositoryImportGraph.configuredAliasPairs("")).isEmpty();
        assertThat(RepositoryImportGraph.configuredAliasPairs(null)).isEmpty();
    }

    @Test
    void preservesWildcardsAndCommentLikeTextInJsonStrings(@TempDir Path root) throws IOException {
        write(root, "tsconfig.json", """
                {
                  // JSONC 注释与尾逗号需要支持，但字符串里的相同符号不能被删除。
                  "compilerOptions": {
                    "paths": {
                      "@/*": ["src/*"],
                      "@theme/*": ["src/theme/*"],
                      "@literal/*": ["src/theme, }/*"],
                    },
                    "note": "literal // text /* not a comment */ and , }",
                    "url": "https://example.com/docs",
                  },
                  "include": ["src/**/*.ts", "src/**/*.vue"],
                }
                """);
        assertThat(RepositoryImportGraph.aliases(root))
                .containsEntry("@/", "src/")
                .containsEntry("@theme/", "src/theme/")
                .containsEntry("@literal/", "src/theme, }/");
        write(root, "src/theme/tokens.ts", "export const color = '#4d72ef';");
        write(root, "src/Card.vue", "<script setup>import { color } from '@theme/tokens'</script><template><div /></template>");
        assertThat(RepositoryImportGraph.resolve(root, root.resolve("src/Card.vue"), 1024 * 1024).packagedFiles())
                .contains("src/theme/tokens.ts");
    }

    @Test
    void repositoryConfiguredAliasWinsOverDetectedConfig(@TempDir Path root) throws IOException {
        write(root, "tsconfig.json", "{ \"compilerOptions\": { \"paths\": { \"@theme/*\": [\"legacy/*\"] } } }");
        write(root, "src/theme/tokens.ts", "export const tokens = { color: '#2563eb' };\n");
        write(root, "legacy/tokens.ts", "export const tokens = { color: 'old' };\n");
        write(root, "src/components/Panel/index.vue", """
                <script setup>
                import { tokens } from '@theme/tokens'
                </script>
                <template><div>{{ tokens.color }}</div></template>
                """);

        var byDefault = RepositoryImportGraph.resolve(root, root.resolve("src/components/Panel/index.vue"), 2 * 1024 * 1024);
        assertThat(byDefault.packagedFiles()).contains("legacy/tokens.ts");
        assertThat(byDefault.packagedFiles()).doesNotContain("src/theme/tokens.ts");

        var configured = RepositoryImportGraph.resolve(root, root.resolve("src/components/Panel/index.vue"),
                2 * 1024 * 1024, "@theme=src/theme");
        assertThat(configured.packagedFiles()).contains("src/theme/tokens.ts");
        assertThat(configured.aliases()).containsEntry("@theme/", "src/theme/");
    }
}
