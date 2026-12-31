package com.company.componenthub.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.beans.factory.annotation.Autowired;
import com.company.componenthub.file.application.FileObjectService;
import com.company.componenthub.file.controller.FileController;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = FileController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "component-hub.auth.jwt-secret=ComponentHubSecurityTestSecret-2026-At-Least-32-Bytes")
class SecurityWebMvcTest {
    @Autowired MockMvc mvc;
    @MockBean FileObjectService fileObjectService;
    @MockBean com.company.componenthub.auth.infrastructure.AuthMapper authMapper;

    @Test
    void rejectsAnonymousAdminRequest() throws Exception {
        mvc.perform(delete("/api/admin/files/1")).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsOrdinaryUserFromAdminRequest() throws Exception {
        mvc.perform(delete("/api/admin/files/1").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void initialPasswordCannotBypassThePageGuard() throws Exception {
        mvc.perform(delete("/api/admin/files/1").with(jwt().jwt(token -> token.claim("passwordChangeRequired", true))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isForbidden());
        org.mockito.Mockito.verifyNoInteractions(fileObjectService);
    }

    @Test
    void allowsMaintainerAndAdmin() throws Exception {
        mvc.perform(delete("/api/admin/files/1").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_MAINTAINER"))))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/admin/files/1").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk());
    }
}
