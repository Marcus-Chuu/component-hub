package com.company.componenthub.ai.model;

import com.company.componenthub.ai.tools.RepoFileReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * description : 基于 Spring AI OpenAI 客户端的模型网关，支持模型白名单和多 API Key 故障切换
 */
@Component
public class DeepSeekModelGateway implements ModelGateway {
    /**
     * 日志记录器
     */
    private static final Logger log = LoggerFactory.getLogger(DeepSeekModelGateway.class);

    /**
     * 默认系统提示词资源路径
     */
    private static final String DEFAULT_SYSTEM_PROMPT_PATH = "classpath:prompt/system-prompt.txt";

    /**
     * 默认模型编码：V4.1 Flash
     */
    private static final String DEFAULT_MODEL = "deepseek-flash";

    /**
     * 可选模型编码：V4 Pro
     */
    private static final String PRO_MODEL = "deepseek-v4-pro";

    /**
     * 需要显式关闭思考模式的 DeepSeek V4 模型，输出可能进入 reasoning_content，
     * 而现有 Spring AI 工具调用链不读取该字段，会导致解析结果为空
     */
    private static final Set<String> THINKING_DISABLED_MODELS = Set.of(DEFAULT_MODEL, PRO_MODEL, "deepseek-v4-flash");

    /**
     * OpenAI 接口基础地址
     */
    private final String baseUrl;

    /**
     * 启用模型白名单
     */
    private final List<ModelOption> models;

    /**
     * API Key 客户端池
     */
    private final List<KeyClient> keyClients;

    /**
     * 当前活动 Key 下标
     */
    private final AtomicInteger activeKeyIndex = new AtomicInteger(0);

    /**
     * 各 Key 不可用截止时间戳（毫秒）
     */
    private final AtomicLongArray unavailableUntil;

    /**
     * Key 失败冷却时长（毫秒）
     */
    private final long keyCooldownMillis;

    /**
     * 系统提示词
     */
    private final String systemPrompt;

    /**
     * 仓库文件读取工具
     */
    private final RepoFileReader repoFileReader;

    /**
     * description : 创建模型网关并初始化每个 API Key 对应的客户端
     *
     * @param properties AI 模型配置
     * @param resourceLoader 资源加载器
     * @param repoFileReader 仓库文件读取工具
     * @param baseUrl OpenAI 接口地址
     * @param legacyApiKey 旧版 API Key
     * @param legacyModel 旧版默认模型
     * @param placeholder API Key 占位符
     */
    public DeepSeekModelGateway(AiModelProperties properties, ResourceLoader resourceLoader, RepoFileReader repoFileReader,
                                @Value("${spring.ai.openai.base-url}") String baseUrl,
                                @Value("${spring.ai.openai.api-key:}") String legacyApiKey,
                                @Value("${spring.ai.openai.chat.options.model:deepseek-flash}") String legacyModel,
                                @Value("${component-hub.ai.api-key-placeholder:replace-with-your-deepseek-api-key}") String placeholder) {
        this.baseUrl = baseUrl;
        this.repoFileReader = repoFileReader;
        this.models = configuredModels(properties, legacyModel);
        List<String> keys = configuredKeys(properties, legacyApiKey, placeholder);
        this.keyClients = keys.stream().map(key -> createClient(baseUrl, key, defaultModelName())).toList();
        this.unavailableUntil = new AtomicLongArray(keyClients.size());
        this.keyCooldownMillis = Math.max(1_000, properties.getKeyCooldown().toMillis());
        this.systemPrompt = loadSystemPrompt(resourceLoader, properties.getSystemPromptPath());
        log.info("模型网关初始化：base-url={}，模型={}，API Key 数={}",
                baseUrl, this.models.stream().map(ModelOption::code).toList(), this.keyClients.size());
    }

    /**
     * description : 使用配置的系统提示词调用模型
     *
     * @param context 组件上下文
     * @param guidance 引导说明
     * @param modelName 模型名称
     * @return 模型文本
     */
    @Override
    public String generate(String context, String guidance, String modelName) {
        return generateWithSystem(systemPrompt, context, guidance, modelName);
    }

    /**
     * description : 按 Key 池顺序调用模型，额度或限流异常时切换下一把 Key
     *
     * @param systemPrompt 系统提示词
     * @param context 组件上下文
     * @param guidance 引导说明
     * @param modelName 模型名称
     * @return 模型文本
     */
    @Override
    public String generateWithSystem(String systemPrompt, String context, String guidance, String modelName) {
        return generate(systemPrompt, context, guidance, modelName, false);
    }

    @Override
    public String generateRuntimeDecision(String systemPrompt, String context, String modelName) {
        return generate(systemPrompt, context, "Select a compatible supplied runtime or stop.", modelName, true);
    }

    @Override
    public String generatePreviewDemo(String systemPrompt, String context, String modelName) {
        return generate(systemPrompt, context, "Generate a Vue demo SFC referencing the real component.", modelName, true);
    }

    private String generate(String systemPrompt, String context, String guidance, String modelName, boolean runtimeDecision) {
        String selectedModel = models.stream().map(ModelOption::code)
                .filter(code -> code.equals(modelName)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("模型未配置或已停用"));
        if (keyClients.isEmpty()) throw new IllegalStateException("模型 API Key 未配置");
        log.info("开始调用模型：model={}，base-url={}，Key 池大小={}", selectedModel, baseUrl, keyClients.size());

        int start = Math.floorMod(activeKeyIndex.get(), keyClients.size());
        RuntimeException lastFailure = null;
        long now = Instant.now().toEpochMilli();
        for (int offset = 0; offset < keyClients.size(); offset++) {
            int index = (start + offset) % keyClients.size();
            if (unavailableUntil.get(index) > now) continue;
            long callStart = System.nanoTime();
            try {
                String userPrompt = "引导说明：" + (guidance == null ? "无" : guidance) + "\n\n组件上下文：\n" + context;
                ChatClient client = runtimeDecision ? keyClients.get(index).runtimeClient() : keyClients.get(index).client();
                var options = chatOptions(selectedModel);
                if (runtimeDecision) options.setInternalToolExecutionEnabled(false);
                String content = client.prompt()
                        .options(options)
                        .system(systemPrompt).user(userPrompt).call().content();
                activeKeyIndex.set(index);
                log.info("模型调用成功：model={}，Key[{}]，耗时 {} ms", selectedModel, index,
                        (System.nanoTime() - callStart) / 1_000_000);
                return content;
            } catch (RuntimeException exception) {
                log.warn("模型 Key[{}] 调用失败，耗时 {} ms，异常={}：{}",
                        index, (System.nanoTime() - callStart) / 1_000_000, exception.getClass().getSimpleName(), exception.getMessage());
                if (!isKeyFailure(exception)) throw exception;
                lastFailure = exception;
                unavailableUntil.set(index, now + keyCooldownMillis);
                activeKeyIndex.compareAndSet(index, (index + 1) % keyClients.size());
            }
        }
        throw new IllegalStateException("所有模型 API Key 均不可用或处于额度冷却期", lastFailure);
    }

    /**
     * description : 查询模型与密钥是否可用
     *
     * @return 健康状态
     */
    @Override
    public ModelHealth check() {
        boolean available = !models.isEmpty() && !keyClients.isEmpty();
        return new ModelHealth(available, available ? "已配置 " + models.size() + " 个模型和 " + keyClients.size() + " 个密钥"
                : "模型或 API Key 未配置，将使用规则兜底");
    }

    /**
     * description : 返回默认模型编码
     *
     * @return 模型编码
     */
    @Override
    public String defaultModelName() {
        return models.getFirst().code();
    }

    /**
     * description : 返回启用模型
     *
     * @return 模型列表
     */
    @Override
    public List<ModelOption> models() {
        return models;
    }

    /**
     * description : 判断异常是否属于密钥、额度或限流故障
     *
     * @param throwable 异常
     * @return 判断结果
     */
    static boolean isKeyFailure(Throwable throwable) {
        for (Throwable current = throwable; current != null; current = current.getCause()) {
            String message = String.valueOf(current.getMessage()).toLowerCase(Locale.ROOT);
            if (message.contains("401") || message.contains("402") || message.contains("429")
                    || message.contains("quota") || message.contains("insufficient balance")
                    || message.contains("rate limit") || message.contains("api key")
                    || message.contains("额度") || message.contains("余额") || message.contains("限流")) {
                return true;
            }
        }
        return false;
    }

    /**
     * description : 创建指定 API Key 的 Spring AI 客户端
     *
     * @param baseUrl 接口地址
     * @param apiKey API Key
     * @param defaultModel 默认模型
     * @return ChatClient
     */
    private KeyClient createClient(String baseUrl, String apiKey, String defaultModel) {
        OpenAiApi api = OpenAiApi.builder().baseUrl(baseUrl).apiKey(apiKey).build();
        OpenAiChatModel model = OpenAiChatModel.builder().openAiApi(api)
                .defaultOptions(OpenAiChatOptions.builder().model(defaultModel).temperature(0.2).build())
                .build();
        ChatClient runtimeClient = ChatClient.create(model);
        ChatClient sourceClient = repoFileReader == null ? runtimeClient : ChatClient.builder(model).defaultTools(repoFileReader).build();
        return new KeyClient(sourceClient, runtimeClient);
    }

    /**
     * description : 规范化模型白名单，空配置时兼容旧模型配置
     *
     * @param properties AI 模型配置
     * @param legacyModel 旧版默认模型
     * @return 模型列表
     */
    private List<ModelOption> configuredModels(AiModelProperties properties, String legacyModel) {
        Map<String, ModelOption> result = new LinkedHashMap<>();
        for (AiModelProperties.ModelOption option : properties.getModels()) {
            if (!option.isEnabled() || option.getCode() == null || option.getCode().isBlank()) continue;
            String code = option.getCode().trim();
            String name = option.getName() == null || option.getName().isBlank() ? code : option.getName().trim();
            result.putIfAbsent(code, new ModelOption(code, name));
        }
        if (result.isEmpty()) {
            String fallback = legacyModel == null || legacyModel.isBlank() ? DEFAULT_MODEL : legacyModel.trim();
            result.put(fallback, new ModelOption(fallback, fallback));
        }
        return List.copyOf(result.values());
    }

    /**
     * description : 构造单次调用参数；V4 系列显式关闭思考模式，保持现有工具调用链兼容
     *
     * @param model 模型编码
     * @return 调用参数
     */
    static OpenAiChatOptions chatOptions(String model) {
        var builder = OpenAiChatOptions.builder().model(model).temperature(0.2);
        if (THINKING_DISABLED_MODELS.contains(model)) {
            builder.extraBody(Map.of("thinking", Map.of("type", "disabled")));
        }
        return builder.build();
    }

    /**
     * description : 去除空值、占位值和重复值后构造密钥池
     *
     * @param properties AI 模型配置
     * @param legacyApiKey 旧版 API Key
     * @param placeholder API Key 占位符
     * @return API Key 列表
     */
    private List<String> configuredKeys(AiModelProperties properties, String legacyApiKey, String placeholder) {
        List<String> candidates = new ArrayList<>(properties.getApiKeys());
        candidates.add(legacyApiKey);
        return candidates.stream().filter(key -> key != null && !key.isBlank())
                .map(String::trim).filter(key -> !key.equals(placeholder)).distinct().toList();
    }

    /**
     * description : 从资源读取非空系统提示词
     *
     * @param resourceLoader 资源加载器
     * @param configuredPath 配置的提示词路径
     * @return 提示词
     */
    private static String loadSystemPrompt(ResourceLoader resourceLoader, String configuredPath) {
        String path = configuredPath == null || configuredPath.isBlank()
                ? DEFAULT_SYSTEM_PROMPT_PATH : configuredPath.trim();
        Resource resource = resourceLoader.getResource(path);
        if (!resource.exists()) {
            throw new IllegalStateException("系统提示词文件不存在: " + path);
        }
        try (InputStream in = resource.getInputStream()) {
            String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            if (content.isBlank()) {
                throw new IllegalStateException("系统提示词文件为空: " + path);
            }
            return content;
        } catch (IOException e) {
            throw new IllegalStateException("读取系统提示词失败: " + path, e);
        }
    }

    /**
     * description : 单个 API Key 对应的客户端
     *
     * @param client 模型客户端
     */
    private record KeyClient(ChatClient client, ChatClient runtimeClient) {
    }
}
