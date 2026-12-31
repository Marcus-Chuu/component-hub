package com.company.componenthub.ai.model;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** SQL/ownership contract checks; production Oracle execution is a separate deployment check. */
class OracleModelLeaseTest {
    @Test void leasesUseShortCommittedTransactionsAndOnlyReleaseTheirOwnSlot() throws Exception {
        var source = mock(DataSource.class); var connection = mock(Connection.class); var jdbc = mock(JdbcTemplate.class);
        when(jdbc.getDataSource()).thenReturn(source); when(source.getConnection()).thenReturn(connection);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        var lease = OracleModelLease.tryAcquire(jdbc, "shared-pool", 1);
        assertThat(lease).isNotNull();
        var owner = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(contains("EXPIRES_AT<=SYSTIMESTAMP"), owner.capture(), eq("shared-pool"), eq(1));
        verify(connection).commit();
        lease.close(); lease.close();
        verify(jdbc, times(1)).update(startsWith("DELETE FROM AI_MODEL_LEASE"), eq("shared-pool"), eq(1), eq(owner.getValue()));
        verify(connection, times(2)).commit();
    }

    @Test void failedRenewalCancelsTheOwnerAndCannotRenewAnExpiredLease() throws Exception {
        var source = mock(DataSource.class); var connection = mock(Connection.class); var jdbc = mock(JdbcTemplate.class);
        when(jdbc.getDataSource()).thenReturn(source); when(source.getConnection()).thenReturn(connection);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        var lease = OracleModelLease.tryAcquire(jdbc, "shared-pool", 1);
        var cancelled = new AtomicBoolean(); lease.onLost(() -> cancelled.set(true));
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);
        try {
            ReflectionTestUtils.invokeMethod(lease, "renew");
            assertThat(cancelled).isTrue();
            verify(jdbc).update(contains("OWNER_ID=? AND EXPIRES_AT>SYSTIMESTAMP"), eq("shared-pool"), eq(1), anyString());
        } finally { lease.close(); }
    }

    @Test void anOccupiedSlotIsNotAcquiredOrReleasedByAnotherOwner() throws Exception {
        var source = mock(DataSource.class); var connection = mock(Connection.class); var jdbc = mock(JdbcTemplate.class);
        when(jdbc.getDataSource()).thenReturn(source); when(source.getConnection()).thenReturn(connection);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);
        assertThat(OracleModelLease.tryAcquire(jdbc, "occupied", 1)).isNull();
        verify(jdbc).update(contains("WHERE NOT EXISTS"), eq("occupied"), eq(1), anyString(), eq("occupied"), eq(1));
        verify(jdbc, never()).update(startsWith("DELETE"), any(Object[].class));
    }

    @Test void databaseFailureStopsAdmissionAndDoesNotLeakTheLocalPermit() throws Exception {
        var source = mock(DataSource.class); var connection = mock(Connection.class); var jdbc = mock(JdbcTemplate.class);
        when(jdbc.getDataSource()).thenReturn(source); when(source.getConnection()).thenReturn(connection);
        when(jdbc.update(anyString(), any(Object[].class))).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("private database detail"));
        var limits = new ModelExecutionProperties(); limits.setSharedLimit(true); limits.setQueueCapacity(0);
        var coordinator = new ModelCallCoordinator(limits, jdbc); var budget = new ModelTokenBudget(new AiModelProperties.ModelOption());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> coordinator.execute("demo", "model", budget, call -> "unexpected"))
                .isInstanceOfSatisfying(ModelCallException.class, error -> assertThat(error.kind()).isEqualTo(ModelCallException.Kind.COORDINATION))
                .hasMessageNotContaining("private database detail");
        doReturn(1).when(jdbc).update(anyString(), any(Object[].class));
        assertThat(coordinator.execute("demo", "model", budget, call -> "recovered")).isEqualTo("recovered");
    }

    @Test void normalReleaseDuringAnInFlightRenewalDoesNotReportLostOwnership() throws Exception {
        var source = mock(DataSource.class); var connection = mock(Connection.class); var jdbc = mock(JdbcTemplate.class);
        when(jdbc.getDataSource()).thenReturn(source); when(source.getConnection()).thenReturn(connection);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        var lease = OracleModelLease.tryAcquire(jdbc, "shared-pool", 1);
        var cancelled = new AtomicBoolean(); lease.onLost(() -> cancelled.set(true));
        var entered = new java.util.concurrent.CountDownLatch(1); var finish = new java.util.concurrent.CountDownLatch(1);
        doAnswer(invocation -> {
            entered.countDown(); finish.await(5, java.util.concurrent.TimeUnit.SECONDS); return 0;
        }).when(jdbc).update(contains("SET EXPIRES_AT="), any(Object[].class));
        try (var pool = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var renewal = pool.submit(() -> ReflectionTestUtils.invokeMethod(lease, "renew"));
            assertThat(entered.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            lease.close(); finish.countDown(); renewal.get(2, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(cancelled).isFalse();
        } finally { finish.countDown(); lease.close(); }
    }
}
