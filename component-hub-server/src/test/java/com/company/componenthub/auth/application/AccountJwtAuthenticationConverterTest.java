package com.company.componenthub.auth.application;

import com.company.componenthub.auth.infrastructure.AuthMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccountJwtAuthenticationConverterTest {
    private final AuthMapper mapper = mock(AuthMapper.class);
    private final AccountJwtAuthenticationConverter converter = new AccountJwtAuthenticationConverter(mapper);
    private Jwt token(Long version) {
        var builder = Jwt.withTokenValue("test").header("alg","HS256").subject("2").claim("roles",List.of("ADMIN"));
        if (version != null) builder.claim("userVersion",version);
        return builder.build();
    }
    @Test void rejectsLegacyRevokedDisabledAndCancelledTokens() {
        when(mapper.findSession(2L)).thenReturn(Optional.of(new AuthMapper.SessionRow(2L,"ENABLED",3)));
        assertThatThrownBy(() -> converter.convert(token(null))).isInstanceOf(InvalidBearerTokenException.class);
        assertThatThrownBy(() -> converter.convert(token(2L))).isInstanceOf(InvalidBearerTokenException.class);
        when(mapper.findSession(2L)).thenReturn(Optional.of(new AuthMapper.SessionRow(2L,"DISABLED",3)));
        assertThatThrownBy(() -> converter.convert(token(3L))).isInstanceOf(InvalidBearerTokenException.class);
        when(mapper.findSession(2L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> converter.convert(token(3L))).isInstanceOf(InvalidBearerTokenException.class);
        verify(mapper,never()).findRoles(2L);
    }
    @Test void usesDatabaseRolesRatherThanOldTokenClaims() {
        when(mapper.findSession(2L)).thenReturn(Optional.of(new AuthMapper.SessionRow(2L,"ENABLED",3)));
        when(mapper.findRoles(2L)).thenReturn(List.of("USER"));
        assertThat(converter.convert(token(3L)).getAuthorities()).extracting("authority").containsExactly("ROLE_USER");
    }
    @Test void carriesDatabasePasswordRotationRequirementIntoTheAuthenticatedPrincipal() {
        when(mapper.findSession(2L)).thenReturn(Optional.of(new AuthMapper.SessionRow(2L,"ENABLED",3,true)));
        when(mapper.findRoles(2L)).thenReturn(List.of("ADMIN"));
        var result = converter.convert(token(3L));
        assertThat(((Jwt) result.getPrincipal()).getClaimAsBoolean("passwordChangeRequired")).isTrue();
    }
}
