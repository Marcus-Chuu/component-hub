package com.company.componenthub.auth.application;

import com.company.componenthub.auth.dto.UserManagementDtos.*;
import com.company.componenthub.auth.infrastructure.AuthMapper;
import com.company.componenthub.auth.infrastructure.UserManagementMapper;
import com.company.componenthub.auth.infrastructure.UserManagementMapper.UserRecord;
import com.company.componenthub.common.error.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserManagementServiceTest {
    private final UserManagementMapper mapper = mock(UserManagementMapper.class);
    private final AuthMapper auth = mock(AuthMapper.class);
    private final CurrentUser current = mock(CurrentUser.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final UserManagementService service = new UserManagementService(mapper, auth, current, encoder);
    private UserRecord row(long id, String status, int deleted) {
        return new UserRecord(id, "E" + id, "用户" + id, 10L, "研发部", status, LocalDateTime.now(), LocalDateTime.now(), 3, deleted);
    }
    @BeforeEach void setUp() {
        when(current.required()).thenReturn(new CurrentUser.UserIdentity(1L,"ADMIN","管理员",10L,List.of("ADMIN")));
        when(mapper.lockAdminRole()).thenReturn(11L);
        when(mapper.lockUser(2L)).thenReturn(Optional.of(row(2,"ENABLED",0)));
        when(mapper.roleOptions()).thenReturn(List.of(new RoleOption("ADMIN","管理员"),new RoleOption("MAINTAINER","维护者"),new RoleOption("USER","普通用户")));
        when(auth.countDepartment(10L)).thenReturn(1);
    }
    @Test void paginatesIncludesCancelledUsersAndNeverReturnsCredentialFields() throws Exception {
        when(mapper.count(any(),any(),any(),any())).thenReturn(2L);
        when(mapper.list(any(),any(),any(),any(),anyLong(),anyLong())).thenReturn(List.of(row(2,"ENABLED",0),row(3,"DISABLED",1)));
        when(mapper.rolesForUsers(List.of(2L,3L))).thenReturn(List.of(new UserManagementMapper.UserRole(2L,"USER"),new UserManagementMapper.UserRole(3L,"ADMIN")));
        var result = service.list("a_b%",null,null,null,2,10);
        assertThat(result.total()).isEqualTo(2);
        assertThat(result.records().get(1).status()).isEqualTo("CANCELLED");
        assertThat(result.records().getFirst().roles()).containsExactly("USER");
        verify(mapper).list("%a\\_b\\%%",null,null,null,10,20);
        var json = new ObjectMapper().findAndRegisterModules().writeValueAsString(result);
        assertThat(json.toLowerCase()).doesNotContain("password", "hash");
    }
    @Test void onlyAdminsMayListOrMutateUsers() {
        when(current.required()).thenReturn(new CurrentUser.UserIdentity(1L,"E1","维护者",10L,List.of("MAINTAINER")));
        assertThatThrownBy(() -> service.list(null,null,null,null,1,20)).isInstanceOf(BusinessException.class).hasMessageContaining("管理员");
        assertThatThrownBy(() -> service.cancel(2L,new CancelUser(3L))).isInstanceOf(BusinessException.class);
        verifyNoInteractions(mapper);
    }
    @Test void createsAccountWithBCryptAndConfiguredRoles() {
        when(mapper.nextId()).thenReturn(8L);
        when(mapper.insert(eq(8L),anyString(),anyString(),eq(10L),anyString(),eq(1L))).thenReturn(1);
        when(mapper.insertRole(8L,"MAINTAINER",1L)).thenReturn(1);
        assertThat(service.create(new CreateUser(" E8 "," 张三 ",10L,"Secret123!","Secret123!",List.of("MAINTAINER")))).isEqualTo(8L);
        var hash = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(mapper).insert(eq(8L),eq("E8"),eq("张三"),eq(10L),hash.capture(),eq(1L));
        assertThat(hash.getValue()).isNotEqualTo("Secret123!");
        assertThat(encoder.matches("Secret123!",hash.getValue())).isTrue();
        verify(mapper).insertRole(8L,"MAINTAINER",1L);
    }
    @Test void passwordResetHashesAndBumpsTheUserVersion() {
        when(mapper.updatePassword(eq(2L),anyString(),eq(3L),eq(1L))).thenReturn(1);
        service.resetPassword(2L,new ResetPassword("NewPassword1!","NewPassword1!",3L));
        var hash = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(mapper).updatePassword(eq(2L),hash.capture(),eq(3L),eq(1L));
        assertThat(encoder.matches("NewPassword1!",hash.getValue())).isTrue();
    }
    @Test void validatesPasswordsBeforeWriting() {
        assertThatThrownBy(() -> service.resetPassword(2L,new ResetPassword("NewPassword1!","different",3L))).hasMessageContaining("不一致");
        assertThatThrownBy(() -> service.resetPassword(2L,new ResetPassword("汉".repeat(30),"汉".repeat(30),3L))).hasMessageContaining("72");
        verify(mapper,never()).updatePassword(anyLong(),anyString(),anyLong(),anyLong());
    }
    @Test void preservesLastAdminAndSelfAndRejectsCancelledOrStaleUsers() {
        when(auth.findRoles(2L)).thenReturn(List.of("ADMIN"));
        when(mapper.countEnabledAdmins()).thenReturn(1L);
        assertThatThrownBy(() -> service.cancel(2L,new CancelUser(3L))).hasMessageContaining("至少保留");
        assertThatThrownBy(() -> service.changeStatus(2L,new ChangeStatus("DISABLED",3L))).hasMessageContaining("至少保留");
        assertThatThrownBy(() -> service.changeRoles(2L,new ChangeRoles(List.of("USER"),3L))).hasMessageContaining("至少保留");
        when(mapper.lockUser(1L)).thenReturn(Optional.of(row(1,"ENABLED",0)));
        assertThatThrownBy(() -> service.cancel(1L,new CancelUser(3L))).hasMessageContaining("当前登录");
        assertThatThrownBy(() -> service.changeRoles(1L,new ChangeRoles(List.of("USER"),3L))).hasMessageContaining("当前账号");
        assertThatThrownBy(() -> service.update(2L,new UpdateUser("新姓名",10L,2L))).hasMessageContaining("刷新");
        when(mapper.lockUser(2L)).thenReturn(Optional.of(row(2,"DISABLED",1)));
        assertThatThrownBy(() -> service.resetPassword(2L,new ResetPassword("Password123","Password123",3L))).hasMessageContaining("已注销");
        verify(mapper,never()).cancel(anyLong(),anyLong(),anyLong());
        verify(mapper,never()).clearRoles(anyLong());
    }
    @Test void changesRolesTransactionallyAndInvalidatesExistingTokens() {
        when(auth.findRoles(2L)).thenReturn(List.of("USER"));
        when(mapper.touch(2L,3L,1L)).thenReturn(1);
        when(mapper.insertRole(2L,"ADMIN",1L)).thenReturn(1);
        service.changeRoles(2L,new ChangeRoles(List.of("ADMIN"),3L));
        var order = inOrder(mapper);
        order.verify(mapper).lockAdminRole(); order.verify(mapper).lockUser(2L);
        order.verify(mapper).touch(2L,3L,1L); order.verify(mapper).clearRoles(2L); order.verify(mapper).insertRole(2L,"ADMIN",1L);
        assertThatThrownBy(() -> service.changeRoles(2L,new ChangeRoles(List.of("SUPERUSER"),3L))).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void cancellationIsLogicalAndDuplicateEmployeeNumbersCannotBeReused() {
        when(auth.findRoles(2L)).thenReturn(List.of("USER"));
        when(mapper.cancel(2L,3L,1L)).thenReturn(1);
        service.cancel(2L,new CancelUser(3L));
        verify(mapper).cancel(2L,3L,1L);
        verify(mapper,never()).clearRoles(anyLong());
        when(mapper.countEmployee("E2")).thenReturn(1);
        assertThatThrownBy(() -> service.create(new CreateUser("E2","测试",10L,"Password123","Password123",List.of("USER")))).hasMessageContaining("已被使用");
        verify(mapper,never()).insert(any(),any(),any(),any(),any(),any());
    }
}
