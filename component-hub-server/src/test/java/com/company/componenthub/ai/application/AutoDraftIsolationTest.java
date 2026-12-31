package com.company.componenthub.ai.application;

import com.company.componenthub.ai.infrastructure.mapper.AutoDraftMapper;
import com.company.componenthub.ai.infrastructure.mapper.AutoDraftSettingMapper;
import com.company.componenthub.ai.model.ModelGateway;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.component.application.AdminComponentService;
import com.company.componenthub.repository.application.RepositoryService;
import com.company.componenthub.repository.application.RepositoryWorktreeService;
import com.company.componenthub.repository.dto.RepositoryDtos.RepositoryItem;
import com.company.componenthub.category.application.CategoryService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AutoDraftIsolationTest {
    private final AutoDraftMapper mapper = mock(AutoDraftMapper.class);
    private final AutoDraftSettingMapper settings = mock(AutoDraftSettingMapper.class);
    private final RepositoryService repositories = mock(RepositoryService.class);
    private final RepositoryWorktreeService checkout = mock(RepositoryWorktreeService.class);
    private final ComponentDiscovery discovery = mock(ComponentDiscovery.class);
    private final AdminComponentService components = mock(AdminComponentService.class);
    private final ModelGateway gateway = mock(ModelGateway.class);
    private final AutoDraftService service = new AutoDraftService(mapper, settings, gateway, mock(AiDraftGenerator.class),
            discovery, mock(PreviewAssembler.class), mock(PreviewVendorBundler.class), new ObjectMapper(),
            components, new AutoDraftProperties(), checkout, repositories,
            mock(CategoryService.class), Runnable::run, Duration.ofSeconds(5), 1024);

    private RepositoryItem repo(long id) {
        return new RepositoryItem(id, id, "sys", "system", 1L, "file:///sample", "main", "", true, "", 1, null, false);
    }

    @Test
    void continuesAfterUnauthorizedAndLogFailureAndRecordsUnchangedRepository() throws Exception {
        when(repositories.enabledRepositories()).thenReturn(List.of(repo(1), repo(2), repo(3)));
        when(checkout.checkout(repo(1), "main")).thenThrow(new BusinessException("REPOSITORY_AUTH", "not authorized"));
        when(mapper.insertLog(1L, null, "FAILED", 0, 0, "not authorized", 0L)).thenThrow(new IllegalStateException());
        Path unchanged = Path.of("unchanged"), changed = Path.of("changed");
        when(checkout.checkout(repo(2), "main")).thenReturn(unchanged);
        when(checkout.checkout(repo(3), "main")).thenReturn(changed);
        when(checkout.commitId(unchanged)).thenReturn("same");
        when(checkout.commitId(changed)).thenReturn("new");
        when(mapper.findLastSuccessCommit(2L)).thenReturn("same");
        when(gateway.defaultModelName()).thenReturn("test");
        when(discovery.discover(eq(changed), eq("test"), any())).thenReturn(new ComponentDiscovery.Discovery(List.of(), 4, List.of()));
        service.run();
        verify(mapper).insertLog(1L, null, "FAILED", 0, 0, "not authorized", 0L);
        verify(mapper).insertLog(eq(2L), eq("same"), eq("SKIPPED"), eq(0), eq(0), contains("无新提交"), eq(0L));
        verify(mapper).insertLog(3L, "new", "SUCCESS", 0, 4, null, 0L);
        verify(settings, times(1)).findOverwrite();
        assertThat(service.isRunning()).isFalse();
    }

    @Test
    void manualRunHonorsSavedPolicyButLeavesProtectedComponentsAlone() throws Exception {
        when(repositories.enabledRepositories()).thenReturn(List.of(repo(1)));
        when(settings.findOverwrite()).thenReturn("OVERWRITE");
        when(gateway.defaultModelName()).thenReturn("test");
        when(checkout.checkout(repo(1), "main")).thenReturn(Path.of("sample"));
        when(mapper.findComponentId("MetricCard")).thenReturn(7L);
        var entry = new ComponentDiscovery.Entry("metric-card.vue", "metric-card");
        when(discovery.discover(any(), any(), any())).thenReturn(new ComponentDiscovery.Discovery(List.of(entry), 0, List.of()));
        assertThat(service.trigger()).isTrue();
        verify(mapper).findWritableDraft(7L, 1L, 0L);
        verifyNoInteractions(components);
        verify(mapper).insertLog(eq(1L), isNull(), eq("SUCCESS"), eq(0), eq(0), contains("跳过已有组件 1 个"), eq(0L));
    }

    @Test
    void truncatesChineseLogAtOracleByteLimit() {
        String summary = AutoDraftService.logSummary("仓库扫描失败🚨".repeat(500));
        assertThat(summary.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(2000);
        assertThat(summary).endsWith("...").doesNotContain("�");
    }
}
