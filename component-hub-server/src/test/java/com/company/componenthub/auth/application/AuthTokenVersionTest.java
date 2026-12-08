package com.company.componenthub.auth.application;

import com.company.componenthub.auth.dto.AuthDtos;
import com.company.componenthub.auth.infrastructure.AuthMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.*;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AuthTokenVersionTest {
    @Test void newlyIssuedTokensCarryTheCurrentAccountVersion() {
        var mapper = mock(AuthMapper.class);
        var encoder = new BCryptPasswordEncoder(4);
        var jwt = mock(JwtEncoder.class);
        when(mapper.findUser("E2")).thenReturn(Optional.of(new AuthMapper.UserRow(2L,"E2","张三",encoder.encode("Password123"),10L,"研发部","ENABLED",7)));
        when(mapper.findRoles(2L)).thenReturn(List.of("USER"));
        when(jwt.encode(any())).thenAnswer(invocation -> {
            JwtEncoderParameters parameters = invocation.getArgument(0);
            assertThat(parameters.getClaims().<Long>getClaim("userVersion")).isEqualTo(7L);
            return Jwt.withTokenValue("versioned-token").header("alg","HS256").claims(c -> c.putAll(parameters.getClaims().getClaims())).build();
        });
        var result = new AuthService(mapper,encoder,jwt,Duration.ofHours(8)).login(new AuthDtos.LoginRequest("E2","Password123"));
        assertThat(result.accessToken()).isEqualTo("versioned-token");
    }
}
