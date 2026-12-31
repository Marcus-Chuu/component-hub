package com.company.componenthub.ai.application;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AiTaskQueueTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final TransactionStatus status = mock(TransactionStatus.class);
    private AiTaskQueue queue() { when(manager.getTransaction(any())).thenReturn(status); return new AiTaskQueue(jdbc, manager); }

    @Test void staleOrCancelledWorkerCannotWriteAResult() {
        var queue = queue();
        when(jdbc.queryForList(contains("for update"), eq(Long.class), eq(3L), eq("old-owner"))).thenReturn(List.of());
        var writes = new AtomicInteger();
        assertThat(queue.mutate(3L, "old-owner", writes::incrementAndGet)).isFalse();
        assertThat(writes.get()).isZero();
    }

    @Test void sourceAndResultWriteFailuresRollbackTheirTransaction() {
        var queue = queue();
        when(jdbc.queryForList(contains("for update"), eq(Long.class), eq(3L), eq("owner"))).thenReturn(List.of(3L));
        assertThatThrownBy(() -> queue.mutate(3L, "owner", () -> { throw new IllegalStateException("insert failed"); }))
                .isInstanceOf(IllegalStateException.class);
        verify(manager).rollback(status);
        verify(manager, never()).commit(any());
    }

    @Test void aCompetingClaimDoesNotReadOrExecuteTheTask() {
        var queue = queue();
        when(jdbc.update(contains("owner_token=?"), anyString(), eq(3L))).thenReturn(0);
        assertThat(queue.claim(3L)).isNull();
        verify(jdbc, never()).queryForObject(anyString(), any(org.springframework.jdbc.core.RowMapper.class), anyLong());
    }

    @Test void retryOfAnActiveOrCompletedTaskDoesNotDeleteItsResult() {
        var queue = queue();
        when(jdbc.queryForList(contains("for update"), eq(Long.class), eq(3L))).thenReturn(List.of());
        assertThatThrownBy(() -> queue.retry(3)).hasMessageContaining("只有失败或已取消");
        verify(jdbc, never()).update(startsWith("delete"), anyLong());
    }

    @Test void retryKeepsTheTaskIdAndClearsPartialDataAtomically() {
        var queue = queue();
        when(jdbc.queryForList(contains("for update"), eq(Long.class), eq(3L))).thenReturn(List.of(3L));
        queue.retry(3);
        verify(jdbc).update("delete from ai_parse_result where task_id=?", 3L);
        verify(jdbc).update("delete from ai_parse_source where task_id=?", 3L);
        verify(jdbc).update(contains("status='PENDING'"), eq(3L));
        verify(manager).commit(status);
    }

    @Test void disabledCreatorIsRejectedBeforeExecutingRepositoryCode() {
        var queue = queue();
        when(jdbc.queryForList(anyString(), eq(String.class), eq(2L))).thenReturn(List.of("USER"));
        when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), eq(2L))).thenReturn(List.of());
        assertThatThrownBy(() -> queue.user(2)).hasMessageContaining("已无维护权限");
    }
}
