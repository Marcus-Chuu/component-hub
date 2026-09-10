package com.company.componenthub.ai.infrastructure.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * description : 自动草稿任务所需的数据访问接口
 */
@Mapper
public interface AutoDraftMapper {

    /**
     * description : 按组件编码查询现有组件主键
     *
     * @param code 组件编码
     * @return 组件主键
     */
    Long findComponentId(@Param("code") String code);

    /**
     * description : 查询系统最近一次成功扫描的提交号
     *
     * @param systemId 系统主键
     * @return Git 提交号
     */
    String findLastSuccessCommit(@Param("systemId") Long systemId);

    /**
     * description : 保存一次自动草稿执行日志
     *
     * @param systemId 系统主键
     * @param commitId Git 提交号
     * @param status 执行状态
     * @param componentCount 生成组件数量
     * @param errorMessage 错误摘要
     * @param userId 系统操作用户
     * @return 受影响行数
     */
    int insertLog(@Param("systemId") Long systemId,
                  @Param("commitId") String commitId,
                  @Param("status") String status,
                  @Param("componentCount") int componentCount,
                  @Param("errorMessage") String errorMessage,
                  @Param("userId") Long userId);
}
