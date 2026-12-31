package com.company.componenthub.ai.application;

import com.company.componenthub.common.error.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/** Oracle owns task admission and completion. No transaction is held during inference or builds. */
@Component
public class AiTaskQueue {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public AiTaskQueue(JdbcTemplate jdbc, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(manager);
    }

    public record Input(long id, String sourceType, Long systemId, String componentType, String entryPath,
                        String branch, String guidance, Long fileId, String modelName, long userId, String owner) { }

    /** 读取发起者的当前有效身份，防止排队期间账号停用或权限撤销后仍执行仓库代码。 */
    public com.company.componenthub.auth.application.CurrentUser.UserIdentity user(long id) {
        var roles = jdbc.queryForList("select r.code from sys_role r join sys_user_role ur on ur.role_id=r.id "
                + "and ur.deleted=0 where ur.user_id=? and r.deleted=0", String.class, id);
        var users = jdbc.query("select u.id,u.employee_no,u.name,u.dept_id from sys_user u "
                + "join sys_department d on d.id=u.dept_id and d.deleted=0 and d.status='ENABLED' "
                + "where u.id=? and u.status='ENABLED' and u.deleted=0 and u.password_change_required=0", (rs, row) ->
                new com.company.componenthub.auth.application.CurrentUser.UserIdentity(rs.getLong(1),
                        rs.getString(2), rs.getString(3), rs.getLong(4), roles), id);
        if (users.isEmpty() || roles.stream().noneMatch(role -> role.equals("ADMIN") || role.equals("MAINTAINER")))
            throw new BusinessException("AUTH_403", "任务发起账号已停用或已无维护权限");
        return users.getFirst();
    }

    /** 按创建时间返回有限候选，领取时再次检查状态以允许多实例竞争。 */
    public List<Long> pending(int limit) {
        return jdbc.queryForList("select id from (select id from ai_parse_task where status='PENDING' "
                + "and deleted=0 order by created_at,id) where rownum <= ?", Long.class, limit);
    }

    /** 在短事务内领取一个待执行任务，返回该次执行专属的所有权标识及持久化输入。 */
    public Input claim(long id) {
        return transactions.execute(status -> {
            String owner = UUID.randomUUID().toString();
            int changed = jdbc.update("update ai_parse_task set status='RUNNING', stage='starting', "
                    + "owner_token=?, lease_until=sys_extract_utc(systimestamp) + numtodsinterval(90,'SECOND'), "
                    + "attempt_count=attempt_count+1, updated_at=systimestamp "
                    + "where id=? and status='PENDING' and deleted=0", owner, id);
            if (changed == 0) return null;
            return jdbc.queryForObject("select id,source_type,system_id,component_type,entry_path,branch_name,"
                    + "guidance,file_id,model_name,created_by from ai_parse_task where id=?",
                    (rs, row) -> new Input(rs.getLong(1), rs.getString(2), rs.getObject(3, Long.class),
                            rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7),
                            rs.getObject(8, Long.class), rs.getString(9), rs.getLong(10), owner), id);
        });
    }

    /** 只续租当前仍有效的执行者，已经失效的租约不能通过续租重新获得执行权。 */
    public boolean renew(Input input) {
        return jdbc.update("update ai_parse_task set lease_until=sys_extract_utc(systimestamp) + numtodsinterval(90,'SECOND') "
                + "where id=? and owner_token=? and status='RUNNING' and lease_until>sys_extract_utc(systimestamp)",
                input.id(), input.owner()) == 1;
    }

    /** 检查任务仍在本次执行者名下，供取消检查使用，不替代写入时的行锁校验。 */
    public boolean owned(long id, String owner) {
        return Integer.valueOf(1).equals(jdbc.queryForObject("select count(*) from ai_parse_task "
                + "where id=? and owner_token=? and status='RUNNING' and lease_until>sys_extract_utc(systimestamp)",
                Integer.class, id, owner));
    }

    /** 在持有任务行锁时检查执行权并写入，取消和重试也使用该行锁，阻止旧执行者覆盖结果。 */
    public boolean mutate(long id, String owner, Runnable action) {
        return Boolean.TRUE.equals(transactions.execute(status -> {
            var rows = jdbc.queryForList("select id from ai_parse_task where id=? and owner_token=? "
                    + "and status='RUNNING' and lease_until>sys_extract_utc(systimestamp) for update", Long.class, id, owner);
            if (rows.isEmpty()) return false;
            action.run();
            return true;
        }));
    }

    /** 将失联任务转换为可人工重试的明确失败状态，不自动重复消耗模型或构建资源。 */
    public int recoverExpired() {
        return jdbc.update("update ai_parse_task set status='FAILED', stage='interrupted', "
                + "error_code='AI_TASK_INTERRUPTED', error_message='执行服务已中断，可从任务记录重试', "
                + "owner_token=null, lease_until=null, updated_at=systimestamp "
                + "where status='RUNNING' and deleted=0 and (lease_until is null or lease_until<=sys_extract_utc(systimestamp))");
    }

    /** 仅重排失败或已取消任务，在同一事务内清除旧的部分结果并保留原输入。 */
    public void retry(long id) {
        transactions.executeWithoutResult(status -> {
            var rows = jdbc.queryForList("select id from ai_parse_task where id=? "
                    + "and status in ('FAILED','CANCELLED') and deleted=0 for update", Long.class, id);
            if (rows.isEmpty()) throw new BusinessException("AI_TASK_409", "只有失败或已取消的任务可以重试，请刷新任务状态");
            jdbc.update("delete from ai_parse_result where task_id=?", id);
            jdbc.update("delete from ai_parse_source where task_id=?", id);
            jdbc.update("update ai_parse_task set status='PENDING',stage='pending',progress=0,error_code=null,"
                    + "error_message=null,owner_token=null,lease_until=null,updated_at=systimestamp where id=?", id);
        });
    }
}
