package com.company.componenthub.ai.model;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 配置按 local / prod 两份 profile 拆分：
 * 公共项在 application.yml，环境相关与敏感项分别在 application-local.yml / application-prod.yml，
 * 三份文件都不允许出现 ${ENV:default} 形式的环境变量占位符。
 */
class AiModelConfigurationTest {
    /**
     * 读取 classpath 上的配置文件文本
     *
     * @param name 文件名
     * @return 文本内容
     */
    private static String content(String name) throws IOException {
        try (var stream = new ClassPathResource(name).getInputStream()) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * 按 profile 叠加配置：profile 文件覆盖公共文件
     *
     * @param profile local 或 prod
     * @return 环境
     */
    private MockEnvironment environment(String profile) throws IOException {
        return environment(profile, true);
    }

    private MockEnvironment environment(String profile, boolean includeBase) throws IOException {
        var environment = new MockEnvironment();
        var loader = new YamlPropertySourceLoader();
        if (includeBase) {
            for (var source : loader.load("application", new ClassPathResource("application.yml"))) {
                environment.getPropertySources().addLast(source);
            }
        }
        for (var source : loader.load(profile, new ClassPathResource("application-" + profile + ".yml"))) {
            environment.getPropertySources().addFirst(source);
        }
        return environment;
    }

    /**
     * description : 绑定模型白名单
     *
     * @param environment 环境
     * @return 模型列表
     */
    private List<AiModelProperties.ModelOption> models(MockEnvironment environment) {
        return Binder.get(environment)
                .bind("component-hub.ai.models", Bindable.listOf(AiModelProperties.ModelOption.class)).get();
    }

    @Test
    void localRetainsFlashAndProAndProdOverridesWithCompanyModels() throws IOException {
        for (String profile : List.of("local", "prod")) {
            var environment = environment(profile);
            var expectedCodes = profile.equals("prod") ? List.of("Qwen3.6-27B-ascend", "deepseek-v4-flash")
                    : List.of("deepseek-flash", "deepseek-v4-pro");
            var expectedNames = profile.equals("prod") ? expectedCodes : List.of("DeepSeek V4.1 Flash", "DeepSeek V4 Pro");
            assertThat(models(environment)).extracting(AiModelProperties.ModelOption::getCode)
                    .containsExactlyElementsOf(expectedCodes);
            assertThat(models(environment)).extracting(AiModelProperties.ModelOption::getName)
                    .containsExactlyElementsOf(expectedNames);
            assertThat(models(environment)).allMatch(AiModelProperties.ModelOption::isEnabled);
            assertThat(environment.getProperty("spring.ai.openai.chat.options.model")).isEqualTo(expectedCodes.getFirst());
            // Profile-local binding must work on its own; inheriting the base list masked the previous typo.
            assertThat(models(environment(profile, false))).extracting(AiModelProperties.ModelOption::getCode)
                    .containsExactlyElementsOf(expectedCodes);
            assertThat(environment.getProperty("spring.ai.models[0].code")).isNull();
        }
    }

    @Test
    void profileModelListReplacesRatherThanMergesTheBaseWhitelist() throws IOException {
        var prod = environment("prod");
        var inherited = new org.springframework.core.env.MapPropertySource("extra-base-model", java.util.Map.of(
                "component-hub.ai.models[2].code", "base-only", "component-hub.ai.models[2].name", "Base only"));
        prod.getPropertySources().addLast(inherited);
        var properties = Binder.get(prod).bind("component-hub.ai", Bindable.of(AiModelProperties.class)).get();
        assertThat(properties.getModels()).extracting(AiModelProperties.ModelOption::getCode)
                .containsExactly("Qwen3.6-27B-ascend", "deepseek-v4-flash");
    }

    @Test
    void deliverableProductionOverlayMatchesTheProfileWithoutSecrets() throws IOException {
        var overlay = new MockEnvironment();
        for (var source : new YamlPropertySourceLoader().load("prod-models",
                new org.springframework.core.io.FileSystemResource("config/ai-models-prod.example.yml"))) {
            overlay.getPropertySources().addFirst(source);
        }
        assertThat(models(overlay)).extracting(AiModelProperties.ModelOption::getCode)
                .containsExactlyElementsOf(models(environment("prod")).stream().map(AiModelProperties.ModelOption::getCode).toList());
        assertThat(overlay.getProperty("spring.ai.openai.chat.options.model")).isEqualTo("Qwen3.6-27B-ascend");
        assertThat(overlay.getProperty("spring.ai.openai.api-key")).isNull();
        assertThat(overlay.getProperty("component-hub.ai.api-keys[0]")).isNull();
    }

    @Test
    void profilesOnlyOverrideEnvironmentSpecificValues() throws IOException {
        var local = environment("local");
        var prod = environment("prod");

        // 敏感项按环境给出：库账密、模型接入、密钥池、JWT 密钥
        // 具体地址与密钥按各环境实际部署填写，这里只校验"库不同、账密不同、密钥非空"
        assertThat(local.getProperty("spring.datasource.url")).contains("localhost:1521");
        assertThat(prod.getProperty("spring.datasource.url")).startsWith("jdbc:oracle:thin:@");
        assertThat(local.getProperty("spring.datasource.url")).isNotEqualTo(prod.getProperty("spring.datasource.url"));
        assertThat(local.getProperty("spring.datasource.username")).isNotBlank();
        assertThat(prod.getProperty("spring.datasource.password")).isNotBlank();
        assertThat(local.getProperty("spring.datasource.password")).isNotEqualTo(prod.getProperty("spring.datasource.password"));
        assertThat(local.getProperty("spring.ai.openai.api-key")).isNotBlank();
        assertThat(prod.getProperty("spring.ai.openai.api-key")).isNotBlank();
        assertThat(prod.getProperty("component-hub.ai.api-keys[0]")).isNotBlank();
        assertThat(local.getProperty("component-hub.auth.jwt-secret")).isNotEqualTo(prod.getProperty("component-hub.auth.jwt-secret"));

        // 环境差异项：存储目录与本地仓库开关（目录按各环境实际部署填写，只校验形态与差异）
        assertThat(local.getProperty("component-hub.storage.upload-dir")).contains("ComponentHub");
        assertThat(prod.getProperty("component-hub.storage.upload-dir")).startsWith("/");
        assertThat(local.getProperty("component-hub.storage.upload-dir"))
                .isNotEqualTo(prod.getProperty("component-hub.storage.upload-dir"));
        assertThat(local.getProperty("component-hub.git.allow-local-file-repositories", Boolean.class)).isTrue();
        assertThat(prod.getProperty("component-hub.git.allow-local-file-repositories", Boolean.class)).isFalse();

        // 企业依赖要打进预览包，两个环境都必须允许执行仓库的依赖安装与打包
        assertThat(local.getProperty("component-hub.preview.bundle.trusted-build-environment", Boolean.class)).isTrue();
        assertThat(prod.getProperty("component-hub.preview.bundle.trusted-build-environment", Boolean.class)).isTrue();
        assertThat(local.getProperty("component-hub.preview.bundle.strict-lockfile", Boolean.class)).isFalse();
        assertThat(prod.getProperty("component-hub.preview.bundle.strict-lockfile", Boolean.class)).isFalse();

        // 公共项来自 application.yml，profile 文件不重复声明
        assertThat(local.getProperty("server.port")).isEqualTo("8080");
        assertThat(prod.getProperty("component-hub.ai.worker-count")).isEqualTo("2");
        assertThat(prod.getProperty("component-hub.ai.auto-draft.overwrite")).isEqualTo("SKIP");
    }

    /**
     * 读取配置文件里的实际配置行（忽略整行注释）
     *
     * @param name 文件名
     * @return 配置行文本
     */
    private static String effectiveConfig(String name) throws IOException {
        return content(name).lines()
                .map(line -> line.stripLeading().startsWith("#") ? "" : line)
                .reduce("", (left, right) -> left + "\n" + right);
    }

    @Test
    void configurationFilesContainNoEnvironmentPlaceholders() throws IOException {
        for (String name : List.of("application.yml", "application-local.yml", "application-prod.yml")) {
            assertThat(effectiveConfig(name)).as(name).doesNotContain("${");
        }
    }
}
