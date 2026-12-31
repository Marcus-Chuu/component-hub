package com.company.componenthub.auth.application;

import com.company.componenthub.common.dto.ApiResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/** Enforce password rotation on the API even if a client skips the page guard. */
public final class PasswordChangeFilter extends OncePerRequestFilter {
    private final ObjectMapper json;
    public PasswordChangeFilter(ObjectMapper json) { this.json = json; }
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt
                && Boolean.TRUE.equals(jwt.getClaim("passwordChangeRequired"))
                && !Set.of("/api/auth/password", "/api/auth/profile").contains(
                        request.getRequestURI().substring(request.getContextPath().length()))) {
            response.setStatus(403);
            response.setCharacterEncoding("UTF-8");
            response.setContentType("application/json");
            json.writeValue(response.getOutputStream(), ApiResponse.failure("PASSWORD_CHANGE_REQUIRED", "请先修改初始密码"));
            return;
        }
        chain.doFilter(request, response);
    }
}
