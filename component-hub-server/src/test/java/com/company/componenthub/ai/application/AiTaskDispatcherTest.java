package com.company.componenthub.ai.application;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.concurrent.Executor;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class AiTaskDispatcherTest {
    private final AiTaskQueue queue = mock(AiTaskQueue.class);
    private final AiTaskService service = mock(AiTaskService.class);
    @Test void rejectedSubmissionRetainsThePendingRowAndReleasesCapacity() {
        Executor executor = command -> { throw new java.util.concurrent.RejectedExecutionException(); };
        var dispatcher = new AiTaskDispatcher(queue, service, executor, 1);
        when(queue.pending(1)).thenReturn(List.of(3L));
        dispatcher.dispatch(); dispatcher.dispatch();
        verify(queue, times(2)).pending(1);
        verify(queue, never()).claim(anyLong());
        verifyNoInteractions(service);
    }
    @Test void aClaimLostToAnotherInstanceIsNotExecuted() {
        var dispatcher = new AiTaskDispatcher(queue, service, Runnable::run, 1);
        when(queue.pending(1)).thenReturn(List.of(3L));
        dispatcher.dispatch();
        verify(queue).claim(3L);
        verifyNoInteractions(service);
    }
    @Test void admittedWorkerRunsOnlyThePersistedInput() {
        var input = new AiTaskQueue.Input(3,"FILE",null,"BASE","Upload.vue",null,null,4L,"model",2,"owner");
        when(queue.pending(1)).thenReturn(List.of(3L));
        when(queue.claim(3)).thenReturn(input);
        var dispatcher = new AiTaskDispatcher(queue, service, Runnable::run, 1);
        dispatcher.dispatch();
        verify(service).executeClaimed(input);
        dispatcher.stop();
        dispatcher.dispatch();
        verify(queue, times(1)).pending(1);
    }

    @Test void workerCannotBeReusedBeforeAnInFlightHeartbeatFinishes() throws Exception {
        var input = new AiTaskQueue.Input(3,"FILE",null,"BASE","Upload.vue",null,null,4L,"model",2,"owner");
        when(queue.pending(1)).thenReturn(List.of(3L)); when(queue.claim(3)).thenReturn(input);
        var enteredService = new java.util.concurrent.CountDownLatch(1);
        var finishService = new java.util.concurrent.CountDownLatch(1);
        var enteredRenew = new java.util.concurrent.CountDownLatch(1);
        var finishRenew = new java.util.concurrent.CountDownLatch(1);
        var returnedWorker = new java.util.concurrent.CountDownLatch(1);
        doAnswer(call -> { enteredService.countDown(); finishService.await(5,java.util.concurrent.TimeUnit.SECONDS); return null; })
                .when(service).executeClaimed(input);
        when(queue.renew(input)).thenAnswer(call -> { enteredRenew.countDown(); finishRenew.await(5,java.util.concurrent.TimeUnit.SECONDS); return false; });
        try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var dispatcher = new AiTaskDispatcher(queue,service,command -> pool.execute(() -> { command.run(); returnedWorker.countDown(); }),1);
            dispatcher.dispatch(); assertThat(enteredService.await(2,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var renewal = Thread.ofVirtual().start(dispatcher::heartbeat);
            assertThat(enteredRenew.await(2,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            finishService.countDown();
            assertThat(returnedWorker.await(100,java.util.concurrent.TimeUnit.MILLISECONDS)).isFalse();
            finishRenew.countDown(); renewal.join(2000);
            assertThat(returnedWorker.await(2,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        } finally { finishService.countDown(); finishRenew.countDown(); }
    }
}
