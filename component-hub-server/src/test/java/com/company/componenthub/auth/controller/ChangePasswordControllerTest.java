package com.company.componenthub.auth.controller;

import com.company.componenthub.auth.application.AuthService;
import com.company.componenthub.auth.infrastructure.AuthMapper;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.*;

@WebMvcTest(AuthController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties="component-hub.auth.jwt-secret=ComponentHubSecurityTestSecret-2026-At-Least-32-Bytes")
class ChangePasswordControllerTest {
    @Autowired MockMvc mvc;
    @MockBean AuthService service;
    @MockBean AuditService audit;
    @MockBean AuthMapper mapper;
    @Test void constrainedSessionCanChangeItsOwnPassword() throws Exception {
        mvc.perform(post("/api/auth/password").with(jwt().jwt(token -> token.subject("2").claim("passwordChangeRequired",true)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"currentPassword\":\"Initial123\",\"password\":\"NewPassword123\",\"confirmPassword\":\"NewPassword123\"}"))
                .andExpect(status().isOk());
        verify(service).changePassword(eq(2L),any());
    }
    @Test void anonymousPasswordChangeIsRejected() throws Exception {
        mvc.perform(post("/api/auth/password").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }
}
