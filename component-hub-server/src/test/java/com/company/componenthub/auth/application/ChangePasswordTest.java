package com.company.componenthub.auth.application;

import com.company.componenthub.auth.dto.AuthDtos;
import com.company.componenthub.auth.infrastructure.AuthMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import java.time.Duration;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ChangePasswordTest {
    private final AuthMapper mapper = mock(AuthMapper.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final AuthService service = new AuthService(mapper, encoder, mock(JwtEncoder.class), Duration.ofHours(1));
    private void account() {
        when(mapper.findUserById(2L)).thenReturn(Optional.of(new AuthMapper.UserRow(2L,"E2","张三",
                encoder.encode("Initial123"),1L,"研发部","ENABLED",3,true)));
    }
    @Test void correctOldPasswordChangesHashAndRevokesThePreviousVersion() {
        account(); when(mapper.changePassword(eq(2L),eq(3L),anyString())).thenReturn(1);
        service.changePassword(2L,new AuthDtos.ChangePasswordRequest("Initial123","NewPassword123","NewPassword123"));
        var hash = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(mapper).changePassword(eq(2L),eq(3L),hash.capture());
        assertThat(encoder.matches("NewPassword123",hash.getValue())).isTrue();
    }
    @Test void rejectsWrongCurrentPasswordSamePasswordAndMismatchedConfirmation() {
        account();
        assertThatThrownBy(() -> service.changePassword(2L,new AuthDtos.ChangePasswordRequest("wrong","NewPassword123","NewPassword123"))).hasMessageContaining("当前密码");
        assertThatThrownBy(() -> service.changePassword(2L,new AuthDtos.ChangePasswordRequest("Initial123","Initial123","Initial123"))).hasMessageContaining("不能与当前密码相同");
        assertThatThrownBy(() -> service.changePassword(2L,new AuthDtos.ChangePasswordRequest("Initial123","NewPassword123","OtherPassword123"))).hasMessageContaining("不一致");
        verify(mapper,never()).changePassword(anyLong(),anyLong(),anyString());
    }
    @Test void concurrentAdministrativeChangesPreventPasswordOverwrite() {
        account();
        assertThatThrownBy(() -> service.changePassword(2L,new AuthDtos.ChangePasswordRequest("Initial123","NewPassword123","NewPassword123"))).hasMessageContaining("账号已变更");
    }
}
