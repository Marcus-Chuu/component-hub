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
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadLocalRandom;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.retry.support.RetryTemplate;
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
    private final AiModelProperties properties;
    private final ModelCallCoordinator coordinator;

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
                                String baseUrl, String legacyApiKey, String legacyModel, String placeholder) {
        this(properties, resourceLoader, repoFileReader, baseUrl, legacyApiKey, legacyModel, placeholder,
                new ModelCallCoordinator(properties.getExecution(), null));
    }

    @Autowired
    public DeepSeekModelGateway(AiModelProperties properties, ResourceLoader resourceLoader, RepoFileReader repoFileReader,
                                @Value("${spring.ai.openai.base-url}") String baseUrl,
                                @Value("${spring.ai.openai.api-key:}") String legacyApiKey,
                                @Value("${spring.ai.openai.chat.options.model:deepseek-flash}") String legacyModel,
                                @Value("${component-hub.ai.api-key-placeholder:replace-with-your-deepseek-api-key}") String placeholder,
                                ModelCallCoordinator coordinator) {
        this.properties = properties;
        this.coordinator = coordinator;
        this.baseUrl = baseUrl;
        this.repoFileReader = repoFileReader;
        this.models = configuredModels(properties, legacyModel);
        for (var model : this.models) {
            new ModelTokenBudget(settings(model.code()));
            for (String key : extras(settings(model.code())).keySet())
                if (Set.of("model", "messages", "tools", "tool_choice", "stream", "max_tokens", "max_completion_tokens").contains(key))
                    throw new IllegalArgumentException("Model extra-body cannot override reserved request fields");
        }
        List<String> keys = configuredKeys(properties, legacyApiKey, placeholder);
        this.keyClients = keys.stream().map(key -> createClient(baseUrl, key, defaultModelName())).toList();
        this.unavailableUntil = new AtomicLongArray(keyClients.size());
        this.keyCooldownMillis = Math.max(1_000, properties.getKeyCooldown().toMillis());
        this.systemPrompt = loadSystemPrompt(resourceLoader, properties.getSystemPromptPath());
        log.info("模型网关初始化：base-url={}，模型={}，API Key 数={}",
                safeEndpoint(baseUrl), this.models.stream().map(ModelOption::code).toList(), this.keyClients.size());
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
        return generate(systemPrompt, context, guidance, modelName, "analysis");
    }

    @Override
    public String generateRuntimeDecision(String systemPrompt, String context, String modelName) {
        return generate(systemPrompt, context, "Select a compatible supplied runtime or stop.", modelName, "runtime");
    }

    @Override
    public String generatePreviewDemo(String systemPrompt, String context, String modelName) {
        return generate(systemPrompt, context, "Generate a Vue demo SFC referencing the real component.", modelName, "demo");
    }

    @Override public boolean managesCallLifecycle() { return true; }
    @Override public Duration subscriptionTimeout() {
        return properties.getExecution().getQueueTimeout().plus(properties.getExecution().getGenerationTimeout())
                .multipliedBy(2).plus(Duration.ofMinutes(15));
    }

    private AiModelProperties.ModelOption settings(String code) {
        return properties.getModels().stream().filter(item -> item.isEnabled() && code.equals(item.getCode() == null ? "" : item.getCode().trim()))
                .findFirst().orElseGet(AiModelProperties.ModelOption::new);
    }

    private static Map<String, Object> extras(AiModelProperties.ModelOption config) {
        var extra = new LinkedHashMap<String, Object>(config.getExtraBody());
        if (!config.getExtraBodyJson().isBlank()) {
            try {
                var json = new ObjectMapper(); var node = json.readTree(config.getExtraBodyJson());
                if (node == null || !node.isObject()) throw new IOException("Expected object");
                node.fields().forEachRemaining(entry -> extra.put(entry.getKey(), json.convertValue(entry.getValue(), Object.class)));
            } catch (IOException invalid) { throw new IllegalArgumentException("Model extra-body-json must be a JSON object"); }
        }
        return extra;
    }

    private String generate(String prompt, String context, String guidance, String modelName, String phase) {
        String selectedModel = models.stream().map(ModelOption::code).filter(code -> code.equals(modelName)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("模型未配置或已停用"));
        if (keyClients.isEmpty()) throw new ModelCallException(ModelCallException.Kind.AUTHENTICATION, "模型 API Key 未配置");
        var config = settings(selectedModel);
        var budget = new ModelTokenBudget(config);
        return coordinator.execute(phase, selectedModel, budget, call -> {
            String userPrompt = "引导说明：" + (guidance == null ? "无" : guidance) + ModelTokenBudget.CONTEXT_MARKER + budget.context(context, call);
            ModelCallException last = null;
            for (int attempt = 1; attempt <= call.limits.getMaxAttempts(); attempt++) {
                call.check();
                call.attemptRequests = 0;
                int index = nextAvailableKey();
                if (index < 0) {
                    if (last != null) throw last;
                    throw new ModelCallException(ModelCallException.Kind.QUOTA, "所有模型密钥处于冷却期，请稍后重试");
                }
                try {
                    boolean plain = !phase.equals("analysis") || repoFileReader == null || RepoFileReader.boundRepository() == null;
                    String content;
                    if (config.isStreaming() && plain) {
                        content = stream(keyClients.get(index).http(), prompt, userPrompt, selectedModel, config, call);
                    } else {
                        ChatClient client = phase.equals("analysis") ? keyClients.get(index).client() : keyClients.get(index).runtimeClient();
                        var options = chatOptions(selectedModel);
                        var extra = new LinkedHashMap<String, Object>();
                        if (options.getExtraBody() != null) extra.putAll(options.getExtraBody());
                        extra.putAll(extras(config)); options.setExtraBody(extra);
                        options.setMaxTokens(budget.outputLimit);
                        if (!phase.equals("analysis")) options.setInternalToolExecutionEnabled(false);
                        content = client.prompt().options(options).system(prompt).user(userPrompt).call().content();
                    }
                    call.check();
                    if (content == null || content.isBlank())
                        throw new ModelCallException(ModelCallException.Kind.INVALID_RESPONSE, "模型未返回正文，请核对思考模式及网关响应格式");
                    activeKeyIndex.set(index);
                    return content;
                } catch (RuntimeException failure) {
                    var classified = classify(failure, call);
                    last = classified;
                    boolean keyFailure = classified.kind() == ModelCallException.Kind.AUTHENTICATION || classified.kind() == ModelCallException.Kind.QUOTA;
                    if (keyFailure) {
                        unavailableUntil.set(index, Instant.now().toEpochMilli() + keyCooldownMillis);
                        activeKeyIndex.set((index + 1) % keyClients.size());
                    }
                    boolean willRetry = attempt < call.limits.getMaxAttempts()
                            && (classified.retryable() || (keyFailure && nextAvailableKey() >= 0));
                    Throwable root = rootCause(failure);
                    log.warn("模型尝试失败：call={} phase={} model={} attempt={}/{} kind={} requests={} remainingMs={} willRetry={} rootType={} reason={}",
                            call.id, phase, selectedModel, attempt, call.limits.getMaxAttempts(),
                            classified.kind(), call.requests, Math.max(0, call.remainingNanos() / 1_000_000),
                            willRetry, root.getClass().getSimpleName(), classified.getMessage());
                    if (!willRetry) throw classified;
                    long exponential = Math.min(30_000, call.limits.getRetryDelay().toMillis() * (1L << (attempt - 1)));
                    long delay = Math.max(exponential + ThreadLocalRandom.current().nextLong(Math.max(1, exponential / 4)), classified.retryAfter().toMillis());
                    if (TimeUnit.MILLISECONDS.toNanos(delay) >= call.remainingNanos())
                        throw new ModelCallException(ModelCallException.Kind.EXECUTION_TIMEOUT, "剩余生成时限不足以等待模型重试");
                    call.progress.accept("model-retrying", "模型服务繁忙，正在退避等待后重试（" + attempt + "/" + call.limits.getMaxAttempts() + "）");
                    try { Thread.sleep(delay); } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt(); throw new ModelCallException(ModelCallException.Kind.CANCELLED, "模型重试已取消");
                    }
                }
            }
            throw last;
        });
    }

    private int nextAvailableKey() {
        int start = Math.floorMod(activeKeyIndex.get(), keyClients.size());
        long now = Instant.now().toEpochMilli();
        for (int i = 0; i < keyClients.size(); i++) {
            int index = (start + i) % keyClients.size();
            if (unavailableUntil.get(index) <= now) return index;
        }
        return -1;
    }

    private static Throwable rootCause(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor != null && cursor.getCause() != null && cursor.getCause() != cursor) {
            cursor = cursor.getCause();
        }
        return cursor == null ? throwable : cursor;
    }

    private static ModelCallException classify(RuntimeException failure, ModelInvocation call) {
        call.check();
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ModelCallException known) return known;
            if (cause instanceof InterruptedException || cause instanceof java.util.concurrent.CancellationException)
                return new ModelCallException(ModelCallException.Kind.CANCELLED, "模型调用已取消");
            if (cause instanceof IOException || cause instanceof org.springframework.web.client.ResourceAccessException)
                return new ModelCallException(ModelCallException.Kind.TRANSIENT, "模型网络连接或响应读取失败");
        }
        return new ModelCallException(ModelCallException.Kind.BAD_REQUEST, "模型调用失败，请核对网关协议、工具支持和请求参数");
    }

    private static String stream(RestClient http, String system, String user, String model, AiModelProperties.ModelOption config, ModelInvocation call) {
        var json = new ObjectMapper();
        var request = json.createObjectNode();
        request.put("model", model).put("temperature", 0.2).put("max_tokens", call.budget.outputLimit).put("stream", true);
        var messages = request.putArray("messages");
        messages.addObject().put("role", "system").put("content", system);
        messages.addObject().put("role", "user").put("content", user);
        var options = chatOptions(model);
        if (options.getExtraBody() != null) options.getExtraBody().forEach((key, value) -> request.set(key, json.valueToTree(value)));
        extras(config).forEach((key, value) -> request.set(key, json.valueToTree(value)));
        return http.post().uri("/v1/chat/completions").contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_EVENT_STREAM).body(request)
                .exchange((outgoing, response) -> {
                    if (response.getHeaders().getContentType() == null
                            || !MediaType.TEXT_EVENT_STREAM.isCompatibleWith(response.getHeaders().getContentType()))
                        throw new ModelCallException(ModelCallException.Kind.BAD_REQUEST, "模型未返回 SSE 流，请关闭 streaming 或核对网关协议");
                    var text = new StringBuilder();
                    var frame = new StringBuilder();
                    boolean complete = false;
                    boolean first = true;
                    try (var reader = new BufferedReader(new InputStreamReader(response.getBody(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            call.check();
                            if (line.isEmpty()) {
                                String data = frame.toString().strip(); frame.setLength(0);
                                if (data.isEmpty()) continue;
                                if (data.equals("[DONE]")) { complete = true; break; }
                                com.fasterxml.jackson.databind.JsonNode event;
                                try { event = json.readTree(data); }
                                catch (com.fasterxml.jackson.core.JsonProcessingException malformed) {
                                    throw new ModelCallException(ModelCallException.Kind.INVALID_RESPONSE, "模型流事件不是合法 JSON，请核对接口协议");
                                }
                                if (event.has("error")) throw new ModelCallException(ModelCallException.Kind.BAD_REQUEST, "模型流返回错误，请核对网关参数");
                                ModelHttpInterceptor.usage(event, call);
                                for (var choice : event.path("choices")) {
                                    var delta = choice.path("delta");
                                    if (delta.has("tool_calls")) throw new ModelCallException(ModelCallException.Kind.BAD_REQUEST, "纯文本模型阶段不允许工具调用");
                                    if (delta.path("content").isTextual()) {
                                        if (first) { call.progress.accept("model-streaming", "已收到模型输出，正在接收生成内容"); first = false; }
                                        text.append(delta.path("content").asText());
                                    }
                                    if (choice.path("finish_reason").asText().equals("stop")) complete = true;
                                }
                            } else if (line.startsWith("data:")) { frame.append(line.substring(5).stripLeading()).append('\n'); }
                        }
                    }
                    if (!complete) throw new ModelCallException(ModelCallException.Kind.TRANSIENT, "模型流意外中断，未收到完成标记");
                    return text.toString();
                });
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
        var httpClient = HttpClient.newBuilder().connectTimeout(properties.getExecution().getConnectTimeout()).build();
        var factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(properties.getExecution().getGenerationTimeout());
        var rest = RestClient.builder().requestFactory(factory).requestInterceptor(new ModelHttpInterceptor());
        OpenAiApi api = OpenAiApi.builder().baseUrl(baseUrl).apiKey(apiKey).restClientBuilder(rest.clone()).build();
        OpenAiChatModel model = OpenAiChatModel.builder().openAiApi(api)
                .retryTemplate(RetryTemplate.builder().maxAttempts(1).build())
                .defaultOptions(OpenAiChatOptions.builder().model(defaultModel).temperature(0.2).build()).build();
        ChatClient runtimeClient = ChatClient.create(model);
        ChatClient sourceClient = repoFileReader == null ? runtimeClient : ChatClient.builder(model).defaultTools(repoFileReader).build();
        RestClient streaming = rest.clone().baseUrl(baseUrl).defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey).build();
        return new KeyClient(sourceClient, runtimeClient, streaming);
    }

    private static String safeEndpoint(String value) {
        try {
            var uri = java.net.URI.create(value);
            return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort());
        } catch (RuntimeException invalid) { return "configured-endpoint"; }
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
    private record KeyClient(ChatClient client, ChatClient runtimeClient, RestClient http) {
    }
}
