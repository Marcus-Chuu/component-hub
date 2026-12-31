package com.company.componenthub.ai.application;

import com.company.componenthub.ai.dto.AutoDraftDtos;
import com.company.componenthub.ai.infrastructure.mapper.AutoDraftMapper;
import com.company.componenthub.ai.infrastructure.mapper.AutoDraftSettingMapper;
import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.common.dto.PageResponse;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.repository.application.RepositoryService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * description : 自动扫描开关与日志服务测试
 */
class AutoDraftControlServiceTest {
    /**
     * 开关数据访问
     */
    private final AutoDraftSettingMapper settingMapper = mock(AutoDraftSettingMapper.class);

    /**
     * 自动草稿数据访问
     */
    private final AutoDraftMapper autoDraftMapper = mock(AutoDraftMapper.class);

    /**
     * 自动草稿配置
     */
    private final AutoDraftProperties properties = new AutoDraftProperties();

    /**
     * 仓库服务
     */
    private final RepositoryService repositoryService = mock(RepositoryService.class);

    /**
     * 扫描执行器
     */
    private final AutoDraftService autoDraftService = mock(AutoDraftService.class);

    /**
     * 当前用户
     */
    private final CurrentUser currentUser = mock(CurrentUser.class);

    /**
     * 审计服务
     */
    private final AuditService auditService = mock(AuditService.class);

    /**
     * description : 构造被测服务
     *
     * @return 服务实例
     */
    private AutoDraftControlService service() {
        when(autoDraftService.overwritePolicy()).thenReturn(properties.getOverwrite());
        return new AutoDraftControlService(settingMapper, autoDraftMapper, properties, repositoryService,
                autoDraftService, currentUser, auditService);
    }

    /**
     * description : 构造管理员身份
     *
     * @param id 用户主键
     * @return 用户身份
     */
    private static CurrentUser.UserIdentity admin(long id) {
        return new CurrentUser.UserIdentity(id, "AD0001", "管理员", 1L, List.of("ADMIN"));
    }

    /**
     * description : 构造维护者身份
     *
     * @param id 用户主键
     * @param departmentId 部门主键
     * @return 用户身份
     */
    private static CurrentUser.UserIdentity maintainer(long id, long departmentId) {
        return new CurrentUser.UserIdentity(id, "FE1001", "维护者", departmentId, List.of("MAINTAINER"));
    }

    @Test
    void readsStoredSwitchInsteadOfConfiguration() {
        when(settingMapper.findEnabled()).thenReturn(true);
        assertThat(service().enabled()).isTrue();
        verify(settingMapper, never()).seed(anyBoolean(), anyLong());
    }

    @Test
    void seedsConfigurationValueWhenSwitchRowMissing() {
        properties.setEnabled(true);
        when(settingMapper.findEnabled()).thenReturn(null, false);
        assertThat(service().enabled()).isFalse();
        verify(settingMapper).seed(true, 0L);
    }

    @Test
    void updatesSwitchAndWritesAudit() {
        when(currentUser.required()).thenReturn(admin(9L));
        when(settingMapper.updateEnabled(true, 9L)).thenReturn(1);
        when(settingMapper.findEnabled()).thenReturn(true);
        when(autoDraftService.isRunning()).thenReturn(false);
        when(autoDraftService.modelName()).thenReturn("deepseek-flash");
        when(repositoryService.enabledRepositories()).thenReturn(List.of());

        AutoDraftDtos.SettingView view = service().updateEnabled(true);

        assertThat(view.enabled()).isTrue();
        assertThat(view.model()).isEqualTo("deepseek-flash");
        verify(auditService).success(eq(9L), eq("AUTO_DRAFT_SETTING_UPDATE"), eq("AUTO_DRAFT_SETTING"), eq(1L), any());
        verify(settingMapper, never()).seed(anyBoolean(), anyLong());
    }

    @Test
    void seedsSwitchRowWhenUpdateAffectsNothing() {
        when(currentUser.required()).thenReturn(admin(9L));
        when(settingMapper.updateEnabled(false, 9L)).thenReturn(0);
        when(settingMapper.findEnabled()).thenReturn(false);
        when(autoDraftService.modelName()).thenReturn("deepseek-flash");
        when(repositoryService.enabledRepositories()).thenReturn(List.of());

        assertThat(service().updateEnabled(false).enabled()).isFalse();
        verify(settingMapper).seed(false, 9L);
    }

    @Test
    void rejectsSwitchUpdateFromMaintainer() {
        when(currentUser.required()).thenReturn(maintainer(7L, 5L));
        assertThatThrownBy(() -> service().updateEnabled(true))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("管理员");
        verify(settingMapper, never()).updateEnabled(anyBoolean(), anyLong());
    }

    @Test
    void rejectsSwitchUpdateWithoutTargetState() {
        when(currentUser.required()).thenReturn(admin(9L));
        assertThatThrownBy(() -> service().updateEnabled(null))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("开关状态");
    }

    @Test
    void persistsOverwriteIndependentlyOfSchedule() {
        when(currentUser.required()).thenReturn(admin(9L));
        when(settingMapper.findEnabled()).thenReturn(false);
        when(settingMapper.updateOverwrite("OVERWRITE", 9L)).thenReturn(1);
        var control = service();
        when(autoDraftService.overwritePolicy()).thenReturn(AutoDraftProperties.OverwritePolicy.OVERWRITE);
        assertThat(control.updateOverwrite("OVERWRITE").overwrite()).isEqualTo("OVERWRITE");
        verify(settingMapper, never()).updateEnabled(anyBoolean(), anyLong());
        verify(auditService).success(eq(9L), eq("AUTO_DRAFT_SETTING_UPDATE"), eq("AUTO_DRAFT_SETTING"), eq(1L), any());
    }

    @Test
    void rejectsInvalidPolicyAndNonAdmin() {
        when(currentUser.required()).thenReturn(admin(9L), maintainer(7L, 5L));
        var control = service();
        assertThatThrownBy(() -> control.updateOverwrite("ALL")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> control.updateOverwrite("OVERWRITE")).hasMessageContaining("管理员");
        verify(settingMapper, never()).updateOverwrite(any(), anyLong());
    }

    @Test
    void triggerReportsRunningConflict() {
        when(currentUser.required()).thenReturn(admin(9L));
        when(autoDraftService.trigger()).thenReturn(false);

        AutoDraftDtos.RunResponse response = service().trigger();

        assertThat(response.started()).isFalse();
        assertThat(response.message()).contains("执行中");
        verify(auditService, never()).success(anyLong(), any(), any(), any(), any());
    }

    @Test
    void triggerStartsScanAndWritesAudit() {
        when(currentUser.required()).thenReturn(admin(9L));
        when(autoDraftService.trigger()).thenReturn(true);

        assertThat(service().trigger().started()).isTrue();
        verify(auditService).success(eq(9L), eq("AUTO_DRAFT_TRIGGER"), eq("AUTO_DRAFT_LOG"), isNull(), any());
    }

    @Test
    void rejectsTriggerFromMaintainer() {
        when(currentUser.required()).thenReturn(maintainer(7L, 5L));
        assertThatThrownBy(() -> service().trigger())
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("管理员");
        verify(autoDraftService, never()).trigger();
    }

    @Test
    void scopesLogsToOwnDepartmentForMaintainer() {
        when(currentUser.required()).thenReturn(maintainer(7L, 5L));
        when(autoDraftMapper.countLogs(5L)).thenReturn(1L);
        when(autoDraftMapper.findLogs(5L, 0, 10)).thenReturn(List.of(
                new AutoDraftDtos.LogItem(1000L, 2L, "基础组件库", "abc1234", "SUCCESS", 3, 8, null, "2026-10-08 03:00:00")));

        PageResponse<AutoDraftDtos.LogItem> page = service().logs(null, null);

        assertThat(page.total()).isEqualTo(1);
        assertThat(page.records()).hasSize(1);
        assertThat(page.records().get(0).skippedCount()).isEqualTo(8);
        assertThat(page.pageNo()).isEqualTo(1);
        assertThat(page.pageSize()).isEqualTo(10);
    }

    @Test
    void showsAllLogsForAdminAndClampsPageSize() {
        when(currentUser.required()).thenReturn(admin(9L));
        when(autoDraftMapper.countLogs(null)).thenReturn(0L);

        PageResponse<AutoDraftDtos.LogItem> page = service().logs(0, 500);

        assertThat(page.records()).isEmpty();
        assertThat(page.pageNo()).isEqualTo(1);
        assertThat(page.pageSize()).isEqualTo(100);
        verify(autoDraftMapper, never()).findLogs(any(), anyInt(), anyInt());
    }
}
