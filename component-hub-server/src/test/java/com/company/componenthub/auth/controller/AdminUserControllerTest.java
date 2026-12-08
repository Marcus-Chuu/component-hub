package com.company.componenthub.auth.controller;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.auth.application.UserManagementService;
import com.company.componenthub.auth.infrastructure.AuthMapper;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.common.dto.PageResponse;
import com.company.componenthub.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import java.util.List;
import java.util.Optional;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AdminUserController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties="component-hub.auth.jwt-secret=ComponentHubSecurityTestSecret-2026-At-Least-32-Bytes")
class AdminUserControllerTest {
    @Autowired MockMvc mvc;
    @MockBean UserManagementService service;
    @MockBean CurrentUser currentUser;
    @MockBean AuditService audit;
    @MockBean AuthMapper mapper;
    @MockBean JwtDecoder decoder;
    @BeforeEach void prepare() {
        when(currentUser.required()).thenReturn(new CurrentUser.UserIdentity(1L,"ADMIN","管理员",1L,List.of("ADMIN")));
        when(service.list(any(),any(),any(),any(),anyInt(),anyInt())).thenReturn(new PageResponse<>(List.of(),1,20,0));
    }
    @Test void deniesAnonymousUsersAndMaintainersForEveryUserManagementOperation() throws Exception {
        mvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());
        for (String role : List.of("USER","MAINTAINER")) {
            var principal = jwt().authorities(new SimpleGrantedAuthority("ROLE_"+role));
            mvc.perform(get("/api/admin/users").with(principal)).andExpect(status().isForbidden());
            mvc.perform(put("/api/admin/users/2/roles").with(principal).contentType(MediaType.APPLICATION_JSON).content("{\"roles\":[\"ADMIN\"],\"versionLock\":0}")).andExpect(status().isForbidden());
            mvc.perform(put("/api/admin/users/2/password").with(principal).contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"Password123\",\"confirmPassword\":\"Password123\",\"versionLock\":0}")).andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/users/2/cancel").with(principal).contentType(MediaType.APPLICATION_JSON).content("{\"versionLock\":0}")).andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }
    @Test void enforcesRevocationThroughTheActualBearerFilterAndDbRoles() throws Exception {
        var token = Jwt.withTokenValue("signed-token").header("alg","HS256").subject("2").claim("userVersion",3L).claim("roles",List.of("ADMIN")).build();
        when(decoder.decode("signed-token")).thenReturn(token);
        when(mapper.findSession(2L)).thenReturn(Optional.of(new AuthMapper.SessionRow(2L,"ENABLED",3)));
        when(mapper.findRoles(2L)).thenReturn(List.of("ADMIN"));
        mvc.perform(get("/api/admin/users").header("Authorization","Bearer signed-token")).andExpect(status().isOk());
        when(mapper.findRoles(2L)).thenReturn(List.of("USER"));
        mvc.perform(get("/api/admin/users").header("Authorization","Bearer signed-token")).andExpect(status().isForbidden());
        when(mapper.findSession(2L)).thenReturn(Optional.of(new AuthMapper.SessionRow(2L,"ENABLED",4)));
        mvc.perform(get("/api/admin/users").header("Authorization","Bearer signed-token")).andExpect(status().isUnauthorized());
        when(mapper.findSession(2L)).thenReturn(Optional.empty());
        mvc.perform(get("/api/admin/users").header("Authorization","Bearer signed-token")).andExpect(status().isUnauthorized());
    }
    @Test void validatesPasswordResetAndAuditsWithoutPasswords() throws Exception {
        var principal = jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
        mvc.perform(put("/api/admin/users/2/password").with(principal).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"short\",\"confirmPassword\":\"short\",\"versionLock\":3}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/admin/users/2/password").with(principal).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"Password123\",\"confirmPassword\":\"Password123\",\"versionLock\":3}")).andExpect(status().isOk());
        verify(audit).success(eq(1L),eq("USER_RESET_PASSWORD"),eq("USER"),eq(2L),argThat(detail -> !detail.contains("Password123")));
    }
}
