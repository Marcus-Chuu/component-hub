package com.company.componenthub.ai.application;

import com.company.componenthub.ai.infrastructure.mapper.AiTaskMapper;
import com.company.componenthub.ai.model.ModelCallProgress;
import com.company.componenthub.ai.model.ModelGateway;
import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.category.application.CategoryService;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.file.application.FileObjectService;
import com.company.componenthub.repository.application.RepositoryService;
import com.company.componenthub.repository.application.RepositoryWorktreeService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.Duration;
import java.util.List;
import java.util.function.BiConsumer;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AiTaskServiceExecutionTest {
    private final AiTaskQueue queue = mock(AiTaskQueue.class);
    private final AiTaskMapper tasks = mock(AiTaskMapper.class);
    private final FileObjectService files = mock(FileObjectService.class);
    private final ModelGateway gateway = mock(ModelGateway.class);
    private final CategoryService categories = mock(CategoryService.class);
    private final AiTaskEventPublisher events = mock(AiTaskEventPublisher.class);
    private AiTaskService service;
    private final AiTaskQueue.Input input = new AiTaskQueue.Input(3,"FILE",null,"BASE","Upload.txt",null,null,4L,"model",2,"owner");

    @BeforeEach void setup() throws Exception {
        when(queue.user(2)).thenReturn(new CurrentUser.UserIdentity(2L,"E2","张三",1L,List.of("ADMIN")));
        when(queue.owned(3,"owner")).thenReturn(true);
        when(queue.mutate(eq(3L),eq("owner"),any())).thenAnswer(call -> { ((Runnable) call.getArgument(2)).run(); return true; });
        when(files.content(4L)).thenReturn("Upload component source".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        when(gateway.managesCallLifecycle()).thenReturn(true);
        when(gateway.check()).thenReturn(new ModelGateway.ModelHealth(true,"ok"));
        when(gateway.generate(anyString(),anyString(),eq("model"))).thenReturn("{\"name\":\"上传\",\"code\":\"Upload\"}");
        when(categories.optionNames(anyString(),isNull())).thenReturn(List.of());
        service = new AiTaskService(tasks,new CurrentUser(),mock(RepositoryService.class),mock(RepositoryWorktreeService.class),
                files,gateway,new AiDraftGenerator(gateway,new RuleDraftParser(),new ObjectMapper()),mock(PreviewAssembler.class),mock(PreviewVendorBundler.class),
                new ObjectMapper(),mock(AuditService.class),events,categories,2097152,Duration.ofSeconds(10),queue);
    }

    @Test void persistedFileTaskCompletesAndRestoresTheCallingSecurityContext() {
        var previous = SecurityContextHolder.getContext();
        service.executeClaimed(input);
        verify(tasks).insertSource(eq(3L),anyString(),isNull(),eq(4L),anyString(),eq(2L));
        verify(tasks).insertResult(eq(3L),contains("Upload"),any(),anyString(),eq("MODEL"),eq(2L));
        verify(tasks).complete(3L,"model",2L);
        assertThat(SecurityContextHolder.getContext()).isSameAs(previous);
    }

    @Test void modelProgressFromAnotherThreadKeepsTheCapturedTaskOwner() throws Exception {
        when(gateway.generate(anyString(),anyString(),eq("model"))).thenAnswer(call -> {
            BiConsumer<String,String> observer = ReflectionTestUtils.invokeMethod(ModelCallProgress.class,"observer");
            try (var pool = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
                pool.submit(() -> observer.accept("model-streaming","接收输出")).get();
            }
            return "{\"name\":\"上传\",\"code\":\"Upload\"}";
        });
        service.executeClaimed(input);
        verify(tasks).updateProgress(3L,"model-streaming",62);
        verify(tasks).complete(3L,"model",2L);
    }

    @Test void lostOwnershipStopsBeforeReadingAndWritingTheFile() {
        when(queue.owned(3,"owner")).thenReturn(false);
        service.executeClaimed(input);
        verifyNoInteractions(files);
        verify(tasks,never()).insertResult(anyLong(),anyString(),any(),anyString(),anyString(),anyLong());
        verify(tasks,never()).complete(anyLong(),anyString(),anyLong());
    }

    @Test void completionWinningACancelRaceIsReportedAsCompletedInsteadOfCancelled() {
        when(tasks.findTask(3L)).thenReturn(new AiTaskMapper.AiTaskRow(3L,"FILE","COMPLETED","completed",100,
                null,"BASE","Upload.txt","model",null,null,2L,null,null));
        when(tasks.findStatus(3L)).thenReturn("COMPLETED");
        var previous = SecurityContextHolder.getContext();
        var context = SecurityContextHolder.createEmptyContext();
        var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test").header("alg","none")
                .subject("2").claim("departmentId",1L).claim("roles",List.of("ADMIN")).build();
        context.setAuthentication(new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt));
        SecurityContextHolder.setContext(context);
        try {
            assertThatThrownBy(() -> service.cancel(3L)).hasMessageContaining("任务已结束");
            verify(events,never()).complete(anyLong());
        } finally { SecurityContextHolder.setContext(previous); }
    }
}
