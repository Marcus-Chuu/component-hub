package com.company.componenthub.ai.application;

import com.company.componenthub.ai.model.ModelGateway;
import com.company.componenthub.ai.tools.RepoFileReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ModelCallContextTest {
    @Test void sourceModelKeepsRepositoryToolsAndRuntimeDecisionWorkerHasNoRepositoryBinding(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("fixture.ts"), "export const fixture = 'source-context';");
        var reader = new RepoFileReader();
        ModelGateway gateway = new ModelGateway() {
            @Override public String generate(String context, String guidance, String modelName) { return reader.readFile("fixture.ts"); }
            @Override public ModelHealth check() { return new ModelHealth(true, "ready"); }
            @Override public String defaultModelName() { return "fixture"; }
            @Override public List<ModelOption> models() { return List.of(); }
        };
        RepoFileReader.bind(root);
        try {
            String source = com.company.componenthub.ai.model.ModelCalls.generate(gateway, null, "", "", "fixture",
                    System.nanoTime() + Duration.ofSeconds(5).toNanos());
            assertThat(source).contains("source-context");
            String runtime = com.company.componenthub.ai.model.ModelCalls.beforeDeadline(() -> String.valueOf(RepoFileReader.boundRepository()),
                    System.nanoTime() + Duration.ofSeconds(5).toNanos());
            assertThat(runtime).isEqualTo("null");
            assertThat(RepoFileReader.boundRepository()).isEqualTo(root);
        } finally { RepoFileReader.unbind(); }
    }
}
