package com.company.componenthub.ai.model;

import com.company.componenthub.ai.tools.RepoFileReader;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RuntimeDecisionGatewayTest {
    @Test void runtimeDiagnosticClientSendsNoRepositoryToolsWhileSourceClientRetainsThem() throws Exception {
        var json = new ObjectMapper();
        var requests = new ArrayList<JsonNode>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(json.readTree(exchange.getRequestBody()));
            byte[] response = """
                    {"id":"local-test","object":"chat.completion","created":0,"model":"test-model",
                    "choices":[{"index":0,"message":{"role":"assistant","content":"{\\"action\\":\\"stop\\"}"},"finish_reason":"stop"}],
                    "usage":{"prompt_tokens":1,"completion_tokens":1,"total_tokens":2}}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (var body = exchange.getResponseBody()) { body.write(response); }
        });
        server.start();
        try {
            var properties = new AiModelProperties();
            properties.setApiKeys(List.of("local-test-only"));
            var gateway = new DeepSeekModelGateway(properties, new DefaultResourceLoader(), new RepoFileReader(),
                    "http://127.0.0.1:" + server.getAddress().getPort(), "", "test-model", "placeholder");
            assertThat(gateway.generateRuntimeDecision("diagnose runtime", "version data", "test-model")).contains("stop");
            gateway.generatePreviewDemo("generate demo", "component source", "test-model");
            gateway.generateWithSystem("parse source", "test source", "", "test-model");
            assertThat(requests).hasSize(3);
            assertThat(requests.getFirst().path("tools").isMissingNode() || requests.getFirst().path("tools").isEmpty()).isTrue();
            assertThat(requests.get(1).path("tools").isMissingNode() || requests.get(1).path("tools").isEmpty()).isTrue();
            assertThat(requests.getLast().path("tools").size()).isPositive();
        } finally { server.stop(0); }
    }
}
