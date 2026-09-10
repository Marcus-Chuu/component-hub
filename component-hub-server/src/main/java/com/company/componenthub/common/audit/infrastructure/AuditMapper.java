package com.company.componenthub.common.audit.infrastructure;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * description : 系统审计日志的数据访问接口
 */
@Mapper
public interface AuditMapper {

    /**
     * description : 写入一条业务审计日志
     *
     * @param userId 业务操作用户
     * @param action 操作编码
     * @param targetType 目标类型
     * @param targetId 目标主键
     * @param result 操作结果
     * @param traceId 请求链路标识
     * @param detail 详情摘要
     * @param actor 创建与更新用户
     * @return 受影响行数
     */
    int insert(@Param("userId") Long userId,
               @Param("action") String action,
               @Param("targetType") String targetType,
               @Param("targetId") Long targetId,
               @Param("result") String result,
               @Param("traceId") String traceId,
               @Param("detail") String detail,
               @Param("actor") Long actor);
}
