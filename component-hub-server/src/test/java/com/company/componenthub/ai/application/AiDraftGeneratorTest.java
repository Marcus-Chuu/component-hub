package com.company.componenthub.ai.application;

import com.company.componenthub.ai.model.ModelCallException;
import com.company.componenthub.ai.model.ModelGateway;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 验证手动和扫描共用的生成策略，特别是重试预算、取消以及规则降级。 */
class AiDraftGeneratorTest {
    private final ModelGateway model = mock(ModelGateway.class);
    private final AiDraftGenerator generator = new AiDraftGenerator(model,new RuleDraftParser(),new ObjectMapper());

    @Test void managedGatewayIsCalledOnceAndItsTypedFieldsAreNormalized() throws Exception {
        when(model.managesCallLifecycle()).thenReturn(true);
        when(model.generate(any(),any(),any())).thenReturn("```json\n{\"code\":\"Upload\",\"props\":[{\"optionalValues\":[\"a\",\"b\"]}]}\n```");
        var result = generator.generate("Upload.vue","BUSINESS","source","hint","model",Long.MAX_VALUE);
        assertThat(result.mode()).isEqualTo("MODEL");
        assertThat(result.draft().componentType()).isEqualTo("BUSINESS");
        assertThat(result.draft().props().getFirst().optionalValues()).isEqualTo("a, b");
        assertThat(result.draft().events()).isEmpty();
        verify(model,times(1)).generate("source","hint","model");
    }

    @Test void legacyGatewayHasOneRetryWithinTheExistingDeadline() throws Exception {
        when(model.generate(any(),any(),any())).thenThrow(new IllegalStateException("temporary"))
                .thenReturn("{\"code\":\"Upload\"}");
        var result = generator.generate("Upload.vue","BASE","source","hint","model",System.nanoTime()+java.time.Duration.ofSeconds(10).toNanos());
        assertThat(result.mode()).isEqualTo("MODEL");
        verify(model,times(2)).generate("source","hint","model");
    }

    @Test void managedFailureFallsBackWithoutAddingAnOuterRetry() throws Exception {
        when(model.managesCallLifecycle()).thenReturn(true);
        when(model.check()).thenReturn(new ModelGateway.ModelHealth(true,"ready"));
        when(model.generate(any(),any(),any())).thenThrow(new IllegalStateException("unavailable"));
        var result = generator.generate("Upload.vue","BASE","source","hint","model",Long.MAX_VALUE);
        assertThat(result.mode()).isEqualTo("RULE_FALLBACK");
        assertThat(result.warnings()).hasSize(2);
        verify(model,times(1)).generate(any(),any(),any());
    }

    @Test void cancellationNeverGeneratesAFallbackDraft() {
        when(model.managesCallLifecycle()).thenReturn(true);
        when(model.generate(any(),any(),any())).thenThrow(new ModelCallException(ModelCallException.Kind.CANCELLED,"cancelled"));
        assertThatThrownBy(() -> generator.generate("Upload.vue","BASE","source","hint","model",Long.MAX_VALUE))
                .isInstanceOf(ModelCallException.class);
        verify(model,never()).check();
    }

    @Test void jsonFencesAcceptTheUnicodeWhitespaceUsedByRuntimeDecisions() throws Exception {
        var node = AiDraftCodec.readJson("\u2000```json\n{\"action\":\"stop\"}\n```\u2000",new ObjectMapper());
        assertThat(node.path("action").asText()).isEqualTo("stop");
    }
}
