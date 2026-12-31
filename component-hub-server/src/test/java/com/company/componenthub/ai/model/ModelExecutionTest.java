package com.company.componenthub.ai.model;

import com.company.componenthub.ai.tools.RepoFileReader;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

class ModelExecutionTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String OK = """
            {"id":"test","object":"chat.completion","created":0,"model":"test-model",
             "choices":[{"index":0,"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}],
             "usage":{"prompt_tokens":12,"completion_tokens":1,"total_tokens":13}}
            """;
    private static AiModelProperties properties() {
        var properties = new AiModelProperties(); properties.setApiKeys(List.of("test-only-key"));
        var option = new AiModelProperties.ModelOption(); option.setCode("test-model"); properties.setModels(List.of(option));
        properties.getExecution().setRetryDelay(Duration.ofMillis(10));
        return properties;
    }
    private static DeepSeekModelGateway gateway(AiModelProperties p, HttpServer server) {
        return new DeepSeekModelGateway(p, new DefaultResourceLoader(), new RepoFileReader(),
                "http://127.0.0.1:" + server.getAddress().getPort(), "", "test-model", "placeholder");
    }
    private static HttpServer server(com.sun.net.httpserver.HttpHandler handler) throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor()); server.createContext("/v1/chat/completions", handler); server.start(); return server;
    }
    private static void respond(HttpExchange exchange, int status, String response) throws IOException {
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8); exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length); try (var stream = exchange.getResponseBody()) { stream.write(bytes); }
    }

    @Test void rateLimitRetriesAreBoundedAndNonRetryableErrorsAreNotRepeated() throws Exception {
        var count = new AtomicInteger();
        var server = server(exchange -> {
            exchange.getRequestBody().readAllBytes();
            int attempt = count.incrementAndGet(); exchange.getResponseHeaders().set("Retry-After", "0");
            respond(exchange, attempt < 3 ? 429 : 200, attempt < 3 ? "{\"error\":{\"message\":\"busy\"}}" : OK);
        });
        try { assertThat(gateway(properties(), server).generatePreviewDemo("system", "context", "test-model")).isEqualTo("ok"); assertThat(count).hasValue(3); }
        finally { server.stop(0); }
        count.set(0);
        server = server(exchange -> { exchange.getRequestBody().readAllBytes(); count.incrementAndGet(); respond(exchange, 400, "{\"error\":{\"message\":\"private-source-and-test-only-key\"}}"); });
        try {
            var gateway = gateway(properties(), server);
            assertThatThrownBy(() -> gateway.generatePreviewDemo("system", "context", "test-model"))
                    .isInstanceOfSatisfying(ModelCallException.class, error -> assertThat(error.kind()).isEqualTo(ModelCallException.Kind.BAD_REQUEST))
                    .hasMessageNotContaining("private-source").hasMessageNotContaining("test-only-key");
            assertThat(count).hasValue(1);
        } finally { server.stop(0); }
    }

    @Test void queueTimeDoesNotConsumeGenerationTimeAndAllPhasesShareOnePermit() throws Exception {
        var active = new AtomicInteger(); var peak = new AtomicInteger(); var delay = new AtomicInteger();
        var server = server(exchange -> {
            exchange.getRequestBody().readAllBytes(); int running = active.incrementAndGet(); peak.accumulateAndGet(running, Math::max);
            try { Thread.sleep(delay.get()); respond(exchange, 200, OK); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            finally { active.decrementAndGet(); }
        });
        var properties = properties(); properties.getExecution().setGenerationTimeout(Duration.ofSeconds(2));
        var gateway = gateway(properties, server);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            gateway.generate("warm", "", "test-model"); delay.set(900);
            var first = pool.submit(() -> gateway.generate("source", "", "test-model"));
            var second = pool.submit(() -> gateway.generatePreviewDemo("demo", "context", "test-model"));
            var third = pool.submit(() -> gateway.generate("other", "", "test-model"));
            assertThat(first.get(8, TimeUnit.SECONDS)).isEqualTo("ok");
            assertThat(second.get(8, TimeUnit.SECONDS)).isEqualTo("ok");
            assertThat(third.get(8, TimeUnit.SECONDS)).isEqualTo("ok");
            assertThat(peak).hasValue(1);
        } finally { server.stop(0); }
    }

    @Test void overflowingToolResultsAreTrimmedBeforeTheNextPhysicalRequest(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("fixture.ts"), "中文🌟".repeat(6000));
        var requests = new java.util.concurrent.CopyOnWriteArrayList<JsonNode>();
        var server = server(exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes(); requests.add(JSON.readTree(body));
            if (requests.size() == 1) respond(exchange, 200, """
                    {"id":"tool","object":"chat.completion","created":0,"model":"test-model",
                     "choices":[{"index":0,"message":{"role":"assistant","tool_calls":[{"id":"read1","type":"function",
                       "function":{"name":"read_repo_file","arguments":"{\\"relativePath\\":\\"fixture.ts\\"}"}}]},"finish_reason":"tool_calls"}]}
                    """);
            else respond(exchange, 200, OK);
        });
        var properties = properties(); properties.getModels().getFirst().setMaxInputTokens(8000);
        try {
            RepoFileReader.bind(root);
            assertThat(gateway(properties, server).generate("entry source", "", "test-model")).isEqualTo("ok");
            assertThat(requests).hasSize(2);
            assertThat(ModelTokenBudget.bytes(requests.getLast().toString()) + 256).isLessThanOrEqualTo(8000);
            var tool = requests.getLast().path("messages").findValues("tool_call_id");
            assertThat(tool).extracting(JsonNode::asText).contains("read1");
            assertThat(requests.getLast().toString()).contains("上下文已按模型预算截断");
        } finally { RepoFileReader.unbind(); server.stop(0); }
    }

    @Test void streamingCollectsUnicodeContentAndStillUsesTheSameRequestBudget() throws Exception {
        var requests = new java.util.concurrent.CopyOnWriteArrayList<JsonNode>();
        var server = server(exchange -> {
            requests.add(JSON.readTree(exchange.getRequestBody())); exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (var out = exchange.getResponseBody()) {
                for (String content : List.of("你", "好🌟")) {
                    out.write(("data: {\"choices\":[{\"delta\":{\"content\":\"" + content + "\"}}]}\n\n").getBytes(StandardCharsets.UTF_8)); out.flush();
                }
                out.write("data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":2}}\n\ndata: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
            }
        });
        var properties = properties(); properties.getModels().getFirst().setStreaming(true);
        properties.getModels().getFirst().setMaxInputTokens(3000);
        try {
            assertThat(gateway(properties, server).generatePreviewDemo("system", "源码🌟".repeat(10_000), "test-model")).isEqualTo("你好🌟");
            assertThat(requests).hasSize(1); assertThat(requests.getFirst().path("stream").asBoolean()).isTrue();
            assertThat(requests.getFirst().path("tools").isMissingNode()).isTrue();
            assertThat(ModelTokenBudget.bytes(requests.getFirst().toString()) + 256).isLessThanOrEqualTo(3000);
            assertThat(requests.getFirst().toString()).doesNotContain("�");
        } finally { server.stop(0); }
    }

    @Test void timedOutQueueAdmissionIsReleasedAndCancellationDoesNotLeakPermits() throws Exception {
        var limits = properties().getExecution(); limits.setQueueTimeout(Duration.ofMillis(100));
        var coordinator = new ModelCallCoordinator(limits, null); var budget = new ModelTokenBudget(new AiModelProperties.ModelOption());
        var entered = new CountDownLatch(1); var finish = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> coordinator.execute("analysis", "model", budget, call -> {
                entered.countDown(); try { finish.await(10, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } return "first";
            }));
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> coordinator.execute("demo", "model", budget, call -> "unexpected"))
                    .isInstanceOfSatisfying(ModelCallException.class, e -> assertThat(e.kind()).isEqualTo(ModelCallException.Kind.QUEUE_TIMEOUT));
            finish.countDown(); assertThat(first.get(2, TimeUnit.SECONDS)).isEqualTo("first");
            assertThat(coordinator.execute("demo", "model", budget, call -> "next")).isEqualTo("next");
        } finally { finish.countDown(); }
    }

    @Test void executionTimeoutCancelsWorkerAndDoesNotRetry() throws Exception {
        var limits = properties().getExecution(); limits.setGenerationTimeout(Duration.ofMillis(100));
        var coordinator = new ModelCallCoordinator(limits, null); var stopped = new CountDownLatch(1);
        assertThatThrownBy(() -> coordinator.execute("demo", "model", new ModelTokenBudget(new AiModelProperties.ModelOption()), call -> {
            try { Thread.sleep(10_000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } finally { stopped.countDown(); } return "late";
        })).isInstanceOfSatisfying(ModelCallException.class, e -> assertThat(e.kind()).isEqualTo(ModelCallException.Kind.EXECUTION_TIMEOUT));
        assertThat(stopped.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(coordinator.execute("demo", "model", new ModelTokenBudget(new AiModelProperties.ModelOption()), call -> "recovered")).isEqualTo("recovered");
    }

    @Test void requestTokenBudgetRejectsOversizedInstructionsAndKeepsToolPairs() throws Exception {
        var option = new AiModelProperties.ModelOption(); option.setMaxInputTokens(2000);
        var budget = new ModelTokenBudget(option); var invocation = new ModelInvocation("test", "demo", "model", System.nanoTime() + Duration.ofSeconds(10).toNanos(), budget, properties().getExecution(), (stage, message) -> { });
        byte[] request = JSON.writeValueAsBytes(java.util.Map.of("messages", List.of(java.util.Map.of("role", "system", "content", "instructions".repeat(2000)))));
        assertThatThrownBy(() -> budget.fit(request, invocation)).isInstanceOfSatisfying(ModelCallException.class, e -> assertThat(e.kind()).isEqualTo(ModelCallException.Kind.CONTEXT_LIMIT));
        assertThat(ModelHttpInterceptor.retryAfter("12")).isEqualTo(Duration.ofSeconds(12));
        assertThat(ModelHttpInterceptor.retryAfter("invalid")).isEqualTo(Duration.ZERO);
    }

    @Test void authenticationCanSwitchKeysButNeverLoopsOverTheSameFailedKey() throws Exception {
        var authorizations = new java.util.concurrent.CopyOnWriteArrayList<String>();
        var server = server(exchange -> {
            exchange.getRequestBody().readAllBytes(); authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            respond(exchange, authorizations.getLast().endsWith("key-a") ? 401 : 200, authorizations.getLast().endsWith("key-a") ? "{}" : OK);
        });
        var properties = properties(); properties.setApiKeys(List.of("key-a", "key-b"));
        try {
            assertThat(gateway(properties, server).generatePreviewDemo("system", "context", "test-model")).isEqualTo("ok");
            assertThat(authorizations).containsExactly("Bearer key-a", "Bearer key-b");
        } finally { server.stop(0); }
    }

    @Test void malformedSuccessfulResponsesAreNotRetriedAsNetworkFailures() throws Exception {
        var count = new AtomicInteger();
        var server = server(exchange -> { exchange.getRequestBody().readAllBytes(); count.incrementAndGet(); respond(exchange, 200, "not-json"); });
        try {
            var gateway = gateway(properties(), server);
            assertThatThrownBy(() -> gateway.generatePreviewDemo("system", "context", "test-model"))
                    .isInstanceOfSatisfying(ModelCallException.class, error -> assertThat(error.kind()).isEqualTo(ModelCallException.Kind.INVALID_RESPONSE));
            assertThat(count).hasValue(1);
        } finally { server.stop(0); }
    }

    @Test void realHttpBodyWaitingIsCancelledAtTheExecutionDeadlineAndTheNextCallRecovers() throws Exception {
        var count = new AtomicInteger(); var finish = new CountDownLatch(1);
        var server = server(exchange -> {
            exchange.getRequestBody().readAllBytes();
            if (count.incrementAndGet() == 1) {
                exchange.getResponseHeaders().set("Content-Type", "application/json"); exchange.sendResponseHeaders(200, 0);
                try (var body = exchange.getResponseBody()) {
                    body.write('{'); body.flush();
                    try { finish.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
                }
            } else respond(exchange, 200, OK);
        });
        var properties = properties(); properties.getExecution().setGenerationTimeout(Duration.ofMillis(700));
        var gateway = gateway(properties, server);
        try {
            assertThatThrownBy(() -> gateway.generatePreviewDemo("system", "context", "test-model"))
                    .isInstanceOfSatisfying(ModelCallException.class, error -> assertThat(error.kind()).isEqualTo(ModelCallException.Kind.EXECUTION_TIMEOUT));
            assertThat(gateway.generatePreviewDemo("system", "context", "test-model")).isEqualTo("ok");
            assertThat(count).hasValue(2);
        } finally { finish.countDown(); server.stop(0); }
    }

    @Test void aFullQueueRejectsWithoutLeakingAdmissionCounts() throws Exception {
        var limits = properties().getExecution(); limits.setQueueCapacity(0);
        var coordinator = new ModelCallCoordinator(limits, null); var budget = new ModelTokenBudget(new AiModelProperties.ModelOption());
        var entered = new CountDownLatch(1); var finish = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> coordinator.execute("analysis", "model", budget, call -> {
                entered.countDown(); try { finish.await(10, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } return "first";
            }));
            assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> coordinator.execute("runtime", "model", budget, call -> "unexpected"))
                    .isInstanceOfSatisfying(ModelCallException.class, e -> assertThat(e.kind()).isEqualTo(ModelCallException.Kind.QUEUE_FULL));
            finish.countDown(); first.get(2, TimeUnit.SECONDS);
            assertThat(coordinator.execute("demo", "model", budget, call -> "next")).isEqualTo("next");
        } finally { finish.countDown(); }
    }

    @Test void enablingStreamingAgainstANonStreamingGatewayFailsOnceWithAProtocolError() throws Exception {
        var count = new AtomicInteger();
        var server = server(exchange -> { exchange.getRequestBody().readAllBytes(); count.incrementAndGet(); respond(exchange, 200, OK); });
        var properties = properties(); properties.getModels().getFirst().setStreaming(true);
        try {
            var gateway = gateway(properties, server);
            assertThatThrownBy(() -> gateway.generatePreviewDemo("system", "context", "test-model"))
                    .isInstanceOfSatisfying(ModelCallException.class, e -> assertThat(e.kind()).isEqualTo(ModelCallException.Kind.BAD_REQUEST));
            assertThat(count).hasValue(1);
        } finally { server.stop(0); }
    }

    @Test void aBrokenStreamIsRetriedWithoutCombiningPartialResultsFromDifferentAttempts() throws Exception {
        var count = new AtomicInteger();
        var server = server(exchange -> {
            exchange.getRequestBody().readAllBytes(); int attempt = count.incrementAndGet();
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream"); exchange.sendResponseHeaders(200, 0);
            String events = attempt == 1 ? "data: {\"choices\":[{\"delta\":{\"content\":\"discard-me\"}}]}\n\n"
                    : "data: {\"choices\":[{\"delta\":{\"content\":\"complete\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n";
            try (var body = exchange.getResponseBody()) { body.write(events.getBytes(StandardCharsets.UTF_8)); }
        });
        var properties = properties(); properties.getModels().getFirst().setStreaming(true);
        try {
            assertThat(gateway(properties, server).generatePreviewDemo("system", "context", "test-model")).isEqualTo("complete");
            assertThat(count).hasValue(2);
        } finally { server.stop(0); }
    }

    @Test void companySpecificJsonParametersPreserveBooleanTypesAndCannotOverrideBudgetFields() throws Exception {
        var requests = new java.util.concurrent.CopyOnWriteArrayList<JsonNode>();
        var server = server(exchange -> { requests.add(JSON.readTree(exchange.getRequestBody())); respond(exchange, 200, OK); });
        var properties = properties(); properties.getModels().getFirst().setExtraBodyJson("{\"chat_template_kwargs\":{\"enable_thinking\":false}}");
        try {
            gateway(properties, server).generatePreviewDemo("system", "context", "test-model");
            assertThat(requests.getFirst().path("chat_template_kwargs").path("enable_thinking").isBoolean()).isTrue();
            assertThat(requests.getFirst().path("chat_template_kwargs").path("enable_thinking").asBoolean()).isFalse();
            properties.getModels().getFirst().setExtraBodyJson("{\"messages\":[]}");
            assertThatIllegalArgumentException().isThrownBy(() -> gateway(properties, server));
        } finally { server.stop(0); }
    }
}
