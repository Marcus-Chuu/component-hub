package com.company.componenthub.option.application;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.option.dto.OptionDtos.*;
import com.company.componenthub.option.infrastructure.OptionMapper;
import com.company.componenthub.option.infrastructure.OptionMapper.OptionRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OptionManagementServiceTest {
    private final OptionMapper mapper=mock(OptionMapper.class);
    private final CurrentUser current=mock(CurrentUser.class);
    private final OptionManagementService service=new OptionManagementService(mapper,current);
    private OptionRow row(boolean system, String status, long refs) {
        return new OptionRow(system?2L:1L,system?"CRM":"DEV",system?"客户系统":"研发部",status,system?1L:null,system?"研发部":null,10,3,
                system?0:refs,0,0,system?refs:0,0,0,0,LocalDateTime.now(),LocalDateTime.now());
    }
    private SaveOption save(boolean system, String status) { return new SaveOption(system?"CRM":"DEV","新名称",status,system?1L:null,10); }
    @BeforeEach void setup() {
        when(current.required()).thenReturn(new CurrentUser.UserIdentity(9L,"ADMIN","管理员",1L,List.of("ADMIN")));
        when(mapper.lockDepartment(1L)).thenReturn(1L);when(mapper.lockSystem(2L)).thenReturn(2L);
        when(mapper.department(1L)).thenReturn(Optional.of(row(false,"ENABLED",0)));
        when(mapper.system(2L)).thenReturn(Optional.of(row(true,"ENABLED",0)));
    }
    @Test void listsDisabledOptionsAndReferenceCountsAndEscapesSearch() {
        when(mapper.departments(any(),any())).thenReturn(List.of(row(false,"DISABLED",4)));
        var items=service.list(Kind.DEPARTMENT,"a_b%","DISABLED");
        assertThat(items.getFirst().status()).isEqualTo("DISABLED");assertThat(items.getFirst().references().users()).isEqualTo(4);
        verify(mapper).departments("%a\\_b\\%%","DISABLED");
    }
    @Test void onlyAdminsMayReadOrWriteOptions() {
        when(current.required()).thenReturn(new CurrentUser.UserIdentity(9L,"M","维护者",1L,List.of("MAINTAINER")));
        assertThatThrownBy(()->service.list(Kind.SYSTEM,null,null)).isInstanceOf(BusinessException.class).hasMessageContaining("管理员");
        assertThatThrownBy(()->service.create(Kind.DEPARTMENT,save(false,"ENABLED"))).isInstanceOf(BusinessException.class);
        verifyNoInteractions(mapper);
    }
    @Test void createsOptionsInExistingTablesAndReservesDeletedCodes() {
        when(mapper.nextDepartmentId()).thenReturn(11L);when(mapper.insertDepartment(eq(11L),any(),eq(9L))).thenReturn(1);
        assertThat(service.create(Kind.DEPARTMENT,new SaveOption(" dev "," 研发部 ","ENABLED",null,null))).isEqualTo(11L);
        verify(mapper).insertDepartment(11L,new SaveOption("DEV","研发部","ENABLED",null,0),9L);
        when(mapper.systemCodeCount("CRM")).thenReturn(1);
        assertThatThrownBy(()->service.create(Kind.SYSTEM,save(true,"ENABLED"))).hasMessageContaining("编码已被使用");
        verify(mapper,never()).insertSystem(any(),any(),any());
    }
    @Test void createsSystemOnlyInAnEnabledDepartment() {
        when(mapper.department(1L)).thenReturn(Optional.of(row(false,"DISABLED",0)));
        assertThatThrownBy(()->service.create(Kind.SYSTEM,save(true,"ENABLED"))).hasMessageContaining("部门已停用");
        when(mapper.department(1L)).thenReturn(Optional.of(row(false,"ENABLED",0)));
        when(mapper.nextSystemId()).thenReturn(22L);when(mapper.insertSystem(eq(22L),any(),eq(9L))).thenReturn(1);
        assertThat(service.create(Kind.SYSTEM,save(true,"ENABLED"))).isEqualTo(22L);
    }
    @Test void disablesReferencedDepartmentsWithoutTouchingExistingUsers() {
        when(mapper.department(1L)).thenReturn(Optional.of(row(false,"ENABLED",20)));
        when(mapper.updateDepartment(eq(1L),any(),eq(3L),eq(9L))).thenReturn(1);
        service.update(Kind.DEPARTMENT,1L,new UpdateOption(save(false,"DISABLED"),3L));
        verify(mapper).updateDepartment(1L,new SaveOption("DEV","新名称","DISABLED",null,0),3L,9L);
        verify(mapper,never()).deleteDepartment(any(),any(),any());
    }
    @Test void rejectsDeletionForBusinessReferencesIncludingArchivedData() {
        when(mapper.department(1L)).thenReturn(Optional.of(row(false,"ENABLED",1)));
        when(mapper.system(2L)).thenReturn(Optional.of(row(true,"DISABLED",1)));
        assertThatThrownBy(()->service.delete(Kind.DEPARTMENT,1L,new DeleteOption(3L))).hasMessageContaining("含历史数据");
        assertThatThrownBy(()->service.delete(Kind.SYSTEM,2L,new DeleteOption(3L))).hasMessageContaining("不能删除");
        verify(mapper,never()).deleteDepartment(any(),any(),any());verify(mapper,never()).deleteSystem(any(),any(),any());
    }
    @Test void deletesUnusedOptionsLogicallyAndRejectsStaleVersions() {
        when(mapper.deleteDepartment(1L,3L,9L)).thenReturn(1);
        service.delete(Kind.DEPARTMENT,1L,new DeleteOption(3L));verify(mapper).deleteDepartment(1L,3L,9L);
        assertThatThrownBy(()->service.delete(Kind.SYSTEM,2L,new DeleteOption(2L))).hasMessageContaining("刷新");
        when(mapper.deleteSystem(2L,3L,9L)).thenReturn(0);
        assertThatThrownBy(()->service.delete(Kind.SYSTEM,2L,new DeleteOption(3L))).hasMessageContaining("新增了引用");
    }
    @Test void preventsMovingReferencedSystemsAcrossDepartments() {
        when(mapper.lockDepartment(4L)).thenReturn(4L);when(mapper.department(4L)).thenReturn(Optional.of(row(false,"ENABLED",0)));
        when(mapper.system(2L)).thenReturn(Optional.of(row(true,"ENABLED",3)));
        var request=new UpdateOption(new SaveOption("CRM","客户系统","ENABLED",4L,10),3L);
        assertThatThrownBy(()->service.update(Kind.SYSTEM,2L,request)).hasMessageContaining("不能变更所属部门");
        when(mapper.system(2L)).thenReturn(Optional.of(row(true,"ENABLED",0)));when(mapper.updateSystem(eq(2L),any(),eq(3L),eq(9L))).thenReturn(1);
        service.update(Kind.SYSTEM,2L,request);verify(mapper).updateSystem(2L,request.option(),3L,9L);
    }
    @Test void canEditAnExistingSystemWhileItsDepartmentIsDisabledButCannotNewlyEnableIt() {
        when(mapper.department(1L)).thenReturn(Optional.of(row(false,"DISABLED",0)));
        when(mapper.system(2L)).thenReturn(Optional.of(row(true,"DISABLED",2)));
        when(mapper.updateSystem(eq(2L),any(),eq(3L),eq(9L))).thenReturn(1);
        service.update(Kind.SYSTEM,2L,new UpdateOption(save(true,"DISABLED"),3L));
        assertThatThrownBy(()->service.update(Kind.SYSTEM,2L,new UpdateOption(save(true,"ENABLED"),3L))).hasMessageContaining("先启用部门");
    }

    @Test void editsCodesWithoutChangingIdsAndRejectsDuplicates() {
        var option = new SaveOption("DEV_NEW", "研发部", "ENABLED", null, 0);
        when(mapper.updateDepartment(1L, option, 3L, 9L)).thenReturn(1);
        service.update(Kind.DEPARTMENT, 1L, new UpdateOption(option, 3L));
        verify(mapper).updateDepartment(1L, option, 3L, 9L);

        when(mapper.departmentCodeCount("TAKEN")).thenReturn(1);
        var duplicate = new SaveOption("TAKEN", "研发部", "ENABLED", null, 0);
        assertThatThrownBy(() -> service.update(Kind.DEPARTMENT, 1L, new UpdateOption(duplicate, 3L)))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.code()).isEqualTo("OPTION_CODE_409"));
    }
}
