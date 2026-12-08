package com.company.componenthub.ai.controller;

import com.company.componenthub.ai.application.AiTaskService;
import com.company.componenthub.ai.dto.AiDtos;
import com.company.componenthub.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AiTaskController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "component-hub.auth.jwt-secret=ComponentHubSecurityTestSecret-2026-At-Least-32-Bytes")
class AiTaskUploadWebMvcTest {
    @Autowired MockMvc mvc;
    @MockBean AiTaskService service;
    @MockBean com.company.componenthub.auth.infrastructure.AuthMapper authMapper;

    @Test
    void createsRepositoryTaskFromMultipartFileWithoutEntryPath() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "index.vue", "text/plain", "<template />".getBytes());
        when(service.createRepositoryUploadTask(eq(1L), eq("BASE"), eq("main"), eq("chat"), eq("说明"), any()))
                .thenReturn(new AiDtos.TaskCreated(23L));

        mvc.perform(multipart("/api/admin/ai/tasks/repository/upload").file(file)
                        .param("systemId", "1").param("componentType", "BASE").param("branch", "main")
                        .param("modelName", "chat").param("guidance", "说明")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_MAINTAINER"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.taskId").value(23));

        verify(service).createRepositoryUploadTask(eq(1L), eq("BASE"), eq("main"), eq("chat"), eq("说明"), any());
    }

    @Test
    void rejectsRepositoryUploadWithoutAFile() throws Exception {
        mvc.perform(multipart("/api/admin/ai/tasks/repository/upload")
                        .param("systemId", "1").param("componentType", "BASE")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_MAINTAINER"))))
                .andExpect(status().isBadRequest());
    }
}
