package com.company.componenthub.ai.model;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Short committed leases; no connection/transaction is held while waiting for a model. */
final class OracleModelLease implements AutoCloseable {
    private static final java.util.concurrent.ScheduledExecutorService RENEWER = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("model-lease-renewer").factory());
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final String scope;
    private final int slot;
    private final String owner;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean lost = new AtomicBoolean();
    private volatile Runnable onLost = () -> { };
    private ScheduledFuture<?> renewal;

    private OracleModelLease(JdbcTemplate jdbc, String scope, int slot, String owner) {
        this.jdbc = jdbc; this.scope = scope; this.slot = slot; this.owner = owner;
        transaction = new TransactionTemplate(new DataSourceTransactionManager(java.util.Objects.requireNonNull(jdbc.getDataSource())));
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setTimeout(5);
    }
    static OracleModelLease tryAcquire(JdbcTemplate jdbc, String scope, int slot) {
        var lease = new OracleModelLease(jdbc, scope, slot, UUID.randomUUID().toString());
        boolean acquired = Boolean.TRUE.equals(lease.transaction.execute(status -> {
            int changed = jdbc.update("UPDATE AI_MODEL_LEASE SET OWNER_ID=?, EXPIRES_AT=SYSTIMESTAMP+NUMTODSINTERVAL(60,'SECOND') "
                    + "WHERE SCOPE_KEY=? AND SLOT_NO=? AND EXPIRES_AT<=SYSTIMESTAMP", lease.owner, scope, slot);
            if (changed == 1) return true;
            // ORA-00001 is handled outside the transaction so the failed insert is rolled back.
            jdbc.update("INSERT INTO AI_MODEL_LEASE(SCOPE_KEY,SLOT_NO,OWNER_ID,EXPIRES_AT) "
                    + "SELECT ?,?,?,SYSTIMESTAMP+NUMTODSINTERVAL(60,'SECOND') FROM DUAL "
                    + "WHERE NOT EXISTS (SELECT 1 FROM AI_MODEL_LEASE WHERE SCOPE_KEY=? AND SLOT_NO=?)", scope, slot, lease.owner, scope, slot);
            return Integer.valueOf(1).equals(jdbc.queryForObject("SELECT COUNT(*) FROM AI_MODEL_LEASE WHERE SCOPE_KEY=? AND SLOT_NO=? AND OWNER_ID=?", Integer.class, scope, slot, lease.owner));
        }));
        if (!acquired) return null;
        lease.renewal = RENEWER.scheduleWithFixedDelay(lease::renew, 10, 10, TimeUnit.SECONDS);
        return lease;
    }
    void onLost(Runnable action) { onLost = action; if (lost.get()) action.run(); }
    private void renew() {
        if (closed.get()) return;
        try {
            Integer changed = transaction.execute(status -> jdbc.update("UPDATE AI_MODEL_LEASE SET EXPIRES_AT=SYSTIMESTAMP+NUMTODSINTERVAL(60,'SECOND') "
                    + "WHERE SCOPE_KEY=? AND SLOT_NO=? AND OWNER_ID=? AND EXPIRES_AT>SYSTIMESTAMP", scope, slot, owner));
            if (!closed.get() && !Integer.valueOf(1).equals(changed) && lost.compareAndSet(false, true)) onLost.run();
        } catch (RuntimeException failure) { if (!closed.get() && lost.compareAndSet(false, true)) onLost.run(); }
    }
    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        if (renewal != null) renewal.cancel(false);
        try { transaction.executeWithoutResult(status -> jdbc.update("DELETE FROM AI_MODEL_LEASE WHERE SCOPE_KEY=? AND SLOT_NO=? AND OWNER_ID=?", scope, slot, owner)); }
        catch (RuntimeException ignored) { /* The short lease expires; never release another owner's slot. */ }
    }
}
