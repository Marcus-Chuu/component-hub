package com.company.componenthub.ai.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Validates the actual serialized request, including tool definitions and all tool rounds. */
final class ModelHttpInterceptor implements ClientHttpRequestInterceptor {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Logger log = LoggerFactory.getLogger(ModelHttpInterceptor.class);
    @Override public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution) throws IOException {
        var call = ModelInvocation.current();
        call.requests++;
        if (++call.attemptRequests > call.limits.getMaxToolRounds() + 1)
            throw new ModelCallException(ModelCallException.Kind.TOOL_LIMIT, "模型工具调用轮次达到上限");
        byte[] bounded = call.budget.fit(body, call);
        request.getHeaders().setContentLength(bounded.length);
        ClientHttpResponse response = null;
        boolean streaming = JSON.readTree(bounded).path("stream").asBoolean();
        boolean handedOff = false;
        long started = System.nanoTime();
        try {
            call.check();
            response = execution.execute(request, bounded);
            call.response.set(response); call.check();
            int status = response.getStatusCode().value();
            if (!response.getStatusCode().is2xxSuccessful()) {
                byte[] error = response.getBody().readNBytes(16 * 1024);
                String retryAfter = response.getHeaders().getFirst("Retry-After");
                ModelCallException failure = httpFailure(status, error, retryAfter);
                log.warn("模型 HTTP 异常：call={} phase={} request={} status={} elapsedMs={} kind={} errorCode={} retryAfter={} reason={}",
                        call.id, call.phase, call.requests, status, (System.nanoTime() - started) / 1_000_000,
                        failure.kind(), safeErrorCode(error), retryAfter == null ? "" : retryAfter, failure.getMessage());
                throw failure;
            }
            if (streaming) {
                ClientHttpResponse live = response;
                handedOff = true;
                return new ClientHttpResponse() {
                    private InputStream body;
                    @Override public HttpStatusCode getStatusCode() throws IOException { return live.getStatusCode(); }
                    @Override public String getStatusText() throws IOException { return live.getStatusText(); }
                    @Override public HttpHeaders getHeaders() { return live.getHeaders(); }
                    @Override public InputStream getBody() throws IOException {
                        if (body == null) body = bounded(live.getBody(), call);
                        return body;
                    }
                    @Override public void close() { call.response.compareAndSet(live, null); live.close(); }
                };
            }
            byte[] data = bounded(response.getBody(), call).readAllBytes();
            usage(JSON.readTree(data), call);
            HttpHeaders headers = new HttpHeaders(); headers.putAll(response.getHeaders());
            String statusText = response.getStatusText(); HttpStatusCode code = response.getStatusCode();
            log.info("模型 HTTP 完成：call={} phase={} status={} request={} elapsedMs={} inputBound={}", call.id, call.phase, status, call.requests,
                    (System.nanoTime() - started) / 1_000_000, call.inputBound);
            return new ClientHttpResponse() {
                @Override public HttpStatusCode getStatusCode() { return code; }
                @Override public String getStatusText() { return statusText; }
                @Override public HttpHeaders getHeaders() { return headers; }
                @Override public InputStream getBody() { return new ByteArrayInputStream(data); }
                @Override public void close() { }
            };
        } catch (com.fasterxml.jackson.core.JsonProcessingException malformed) {
            log.warn("模型 HTTP 响应 JSON 解析异常：call={} phase={} request={} elapsedMs={} causeType={} location={}",
                    call.id, call.phase, call.requests, (System.nanoTime() - started) / 1_000_000,
                    malformed.getClass().getSimpleName(),
                    malformed.getLocation() == null ? "unknown" : malformed.getLocation().getLineNr() + ":" + malformed.getLocation().getColumnNr());
            throw new ModelCallException(ModelCallException.Kind.INVALID_RESPONSE, "模型未返回合法 JSON，请核对接口协议");
        } catch (IOException transport) {
            call.check();
            Throwable root = rootCause(transport);
            log.warn("模型 HTTP 传输异常：call={} phase={} request={} elapsedMs={} causeType={} cause={}",
                    call.id, call.phase, call.requests, (System.nanoTime() - started) / 1_000_000,
                    root.getClass().getSimpleName(), safeTransportMessage(root.getMessage()));
            throw new ModelCallException(ModelCallException.Kind.TRANSIENT, "模型网络连接或响应读取失败");
        } finally {
            if (response != null && !handedOff) {
                call.response.compareAndSet(response, null); response.close();
            }
        }
    }
    private static InputStream bounded(InputStream stream, ModelInvocation call) {
        return new FilterInputStream(stream) {
            private int read;
            @Override public int read() throws IOException { byte[] one = new byte[1]; return read(one, 0, 1) < 0 ? -1 : one[0] & 255; }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                call.check(); int count = in.read(b, off, Math.min(len, 8192)); call.check();
                if (count > 0 && (read += count) > call.limits.getMaxResponseBytes())
                    throw new ModelCallException(ModelCallException.Kind.RESPONSE_LIMIT, "模型响应超过大小限制");
                return count;
            }
        };
    }
    static void usage(JsonNode root, ModelInvocation call) {
        if (root == null) return;
        var usage = root.path("usage");
        if (call.usageRequest != call.requests) {
            call.usageRequest = call.requests; call.requestPromptTokens = 0; call.requestCompletionTokens = 0;
        }
        if (usage.path("prompt_tokens").isNumber()) {
            long count = Math.max(0, usage.path("prompt_tokens").asLong());
            call.promptTokens = Math.max(0, call.promptTokens) + Math.max(0, count - call.requestPromptTokens);
            call.requestPromptTokens = Math.max(count, call.requestPromptTokens);
        }
        if (usage.path("completion_tokens").isNumber()) {
            long count = Math.max(0, usage.path("completion_tokens").asLong());
            call.completionTokens = Math.max(0, call.completionTokens) + Math.max(0, count - call.requestCompletionTokens);
            call.requestCompletionTokens = Math.max(count, call.requestCompletionTokens);
        }
        for (var choice : root.path("choices")) {
            if (choice.path("finish_reason").asText().equals("length"))
                throw new ModelCallException(ModelCallException.Kind.INVALID_RESPONSE, "模型输出达到 token 上限，请精简任务或提高输出预算");
        }
    }
    private static ModelCallException httpFailure(int status, byte[] body, String retryAfter) {
        String text = new String(body, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        if (status == 400 && (text.contains("context_length") || text.contains("maximum context") || text.contains("too many tokens")))
            return new ModelCallException(ModelCallException.Kind.CONTEXT_LIMIT, "企业模型报告上下文超限，请下调输入预算并核对模型窗口");
        if (status == 401 || status == 403) return new ModelCallException(ModelCallException.Kind.AUTHENTICATION, "模型认证失败（HTTP " + status + "）");
        if (status == 402) return new ModelCallException(ModelCallException.Kind.QUOTA, "模型额度不足（HTTP 402）");
        if (status == 429) return new ModelCallException(ModelCallException.Kind.RATE_LIMIT, "模型服务繁忙或限流（HTTP 429）", retryAfter(retryAfter));
        if (status == 408 || status >= 500) return new ModelCallException(ModelCallException.Kind.TRANSIENT, "模型服务暂时不可用（HTTP " + status + "）", retryAfter(retryAfter));
        return new ModelCallException(ModelCallException.Kind.BAD_REQUEST, "模型接口拒绝请求（HTTP " + status + "），请核对协议及参数");
    }
    private static String safeErrorCode(byte[] body) {
        if (body == null || body.length == 0) return "";
        try {
            JsonNode root = JSON.readTree(body);
            JsonNode err = root.path("error");
            String code = err.path("code").asText("");
            if (code.isBlank()) code = err.path("type").asText("");
            if (code.isBlank()) code = root.path("code").asText("");
            return code.matches("[A-Za-z0-9._-]{1,64}") ? code : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    private static Throwable rootCause(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor != null && cursor.getCause() != null && cursor.getCause() != cursor) {
            cursor = cursor.getCause();
        }
        return cursor == null ? throwable : cursor;
    }

    private static String safeTransportMessage(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String cleaned = raw.replaceAll("(?i)(bearer\\s+|sk-)[a-z0-9._-]+", "$1***")
                .replaceAll("[\\r\\n]+", " ")
                .trim();
        return cleaned.length() > 180 ? cleaned.substring(0, 180) + "..." : cleaned;
    }

    static Duration retryAfter(String header) {
        if (header == null) return Duration.ZERO;
        try { return Duration.ofSeconds(Math.min(7200, Math.max(0, Long.parseLong(header.trim())))); }
        catch (RuntimeException ignored) {
            try { Duration d = Duration.between(java.time.Instant.now(), ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()); return d.isNegative() ? Duration.ZERO : d.compareTo(Duration.ofHours(2)) > 0 ? Duration.ofHours(2) : d; }
            catch (RuntimeException invalid) { return Duration.ZERO; }
        }
    }
}
