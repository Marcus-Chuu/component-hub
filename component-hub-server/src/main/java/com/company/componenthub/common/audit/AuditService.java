package com.company.componenthub.common.audit;

import com.company.componenthub.common.audit.infrastructure.AuditMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * description : 审计日志应用服务；审计失败只记录告警，不影响主业务事务
 */
@Service
public class AuditService {
    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    /**
     * 审计数据访问
     */
    private final AuditMapper auditMapper;

    /**
     * description : 创建审计日志服务
     *
     * @param auditMapper 审计数据访问接口
     */
    public AuditService(AuditMapper auditMapper) {
        this.auditMapper = auditMapper;
    }

    /**
     * description : 记录成功审计事件
     *
     * @param userId 用户主键
     * @param action 操作编码
     * @param targetType 目标类型
     * @param targetId 目标主键
     * @param detail 详情
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void success(Long userId, String action, String targetType, Long targetId, String detail) {
        record(userId, action, targetType, targetId, "SUCCESS", detail);
    }

    /**
     * description : 记录失败审计
     *
     * @param userId 用户主键
     * @param action 动作
     * @param targetType 目标类型
     * @param targetId 目标主键
     * @param detail 摘要
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failed(Long userId, String action, String targetType, Long targetId, String detail) {
        record(userId, action, targetType, targetId, "FAILED", detail);
    }

    /**
     * description : 截断审计详情并持久化
     *
     * @param userId 用户主键
     * @param action 操作编码
     * @param targetType 目标类型
     * @param targetId 目标主键
     * @param result 结果
     * @param detail 详情
     */
    private void record(Long userId, String action, String targetType, Long targetId, String result, String detail) {
        try {
            Long actor = userId == null ? 0L : userId;
            String safeDetail = detail == null ? null : detail.substring(0, Math.min(detail.length(), 1000));
            auditMapper.insert(userId, action, targetType, targetId, result, MDC.get("traceId"), safeDetail, actor);
        } catch (Exception exception) {
            log.warn("Unable to persist audit event action={} targetType={} targetId={}",
                    action, targetType, targetId, exception);
        }
    }
}
