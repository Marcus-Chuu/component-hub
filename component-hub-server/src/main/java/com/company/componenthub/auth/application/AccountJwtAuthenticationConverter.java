package com.company.componenthub.auth.application;

import com.company.componenthub.auth.infrastructure.AuthMapper;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** A user's database version revokes existing JWTs after account/password/role changes. */
public final class AccountJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {
    private final AuthMapper mapper;
    public AccountJwtAuthenticationConverter(AuthMapper mapper) { this.mapper = mapper; }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        Long id;
        try { id = Long.valueOf(jwt.getSubject()); }
        catch (NumberFormatException exception) { throw invalid(); }
        Object version = jwt.getClaim("userVersion");
        if (!(version instanceof Number number)) throw invalid();
        var user = mapper.findSession(id).orElseThrow(this::invalid);
        if (!"ENABLED".equals(user.status()) || number.longValue() != user.versionLock()) throw invalid();
        var roles = mapper.findRoles(id);
        var principal = Jwt.withTokenValue(jwt.getTokenValue()).headers(headers -> headers.putAll(jwt.getHeaders()))
                .claims(claims -> claims.putAll(jwt.getClaims()))
                .claim("roles", roles).claim("passwordChangeRequired", user.passwordChangeRequired()).build();
        var authorities = roles.stream().map(code -> new SimpleGrantedAuthority("ROLE_" + code)).toList();
        return new JwtAuthenticationToken(principal, authorities);
    }

    private InvalidBearerTokenException invalid() { return new InvalidBearerTokenException("账号或登录凭证已变更，请重新登录"); }
}
