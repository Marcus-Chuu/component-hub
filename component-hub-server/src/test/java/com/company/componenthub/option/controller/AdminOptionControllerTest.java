package com.company.componenthub.option.controller;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.auth.infrastructure.AuthMapper;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.config.SecurityConfig;
import com.company.componenthub.option.application.OptionManagementService;
import com.company.componenthub.option.dto.OptionDtos.Kind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import java.util.List;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AdminOptionController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties="component-hub.auth.jwt-secret=ComponentHubSecurityTestSecret-2026-At-Least-32-Bytes")
class AdminOptionControllerTest {
    @Autowired MockMvc mvc;
    @MockBean OptionManagementService service;
    @MockBean AuditService audit;
    @MockBean CurrentUser current;
    @MockBean AuthMapper auth;
    @BeforeEach void setup() { when(current.required()).thenReturn(new CurrentUser.UserIdentity(1L,"ADMIN","管理员",1L,List.of("ADMIN"))); }
    @Test void blocksAnonymousOrdinaryUsersAndMaintainers() throws Exception {
        mvc.perform(get("/api/admin/options/departments")).andExpect(status().isUnauthorized());
        for(String role:List.of("USER","MAINTAINER")) {
            var identity=jwt().authorities(new SimpleGrantedAuthority("ROLE_"+role));
            mvc.perform(get("/api/admin/options/departments").with(identity)).andExpect(status().isForbidden());
            mvc.perform(post("/api/admin/options/systems").with(identity).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
            mvc.perform(put("/api/admin/options/departments/1").with(identity).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
            mvc.perform(delete("/api/admin/options/departments/1").with(identity).contentType(MediaType.APPLICATION_JSON).content("{\"versionLock\":3}")).andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }
    @Test void validatesNestedRequestsAndRecordsAdministrativeActions() throws Exception {
        var identity=jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
        mvc.perform(put("/api/admin/options/departments/1").with(identity).contentType(MediaType.APPLICATION_JSON).content("{\"option\":{\"code\":\"DEV\",\"name\":\"\",\"status\":\"ENABLED\"},\"versionLock\":3}")).andExpect(status().isBadRequest());
        when(service.create(eq(Kind.DEPARTMENT),any())).thenReturn(10L);
        mvc.perform(post("/api/admin/options/departments").with(identity).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"DEV\",\"name\":\"研发部\",\"status\":\"ENABLED\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(10));
        mvc.perform(delete("/api/admin/options/systems/2").with(identity).contentType(MediaType.APPLICATION_JSON).content("{\"versionLock\":3}")).andExpect(status().isOk());
        verify(audit).success(eq(1L),eq("OPTION_CREATE"),eq("DEPARTMENT"),eq(10L),anyString());
        verify(service).delete(eq(Kind.SYSTEM),eq(2L),any());
        mvc.perform(get("/api/admin/options/roles").with(identity)).andExpect(status().isBadRequest());
    }
}
