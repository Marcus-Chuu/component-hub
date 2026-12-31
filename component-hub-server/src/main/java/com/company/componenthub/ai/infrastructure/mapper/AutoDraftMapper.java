package com.company.componenthub.ai.infrastructure.mapper;

import com.company.componenthub.ai.dto.AutoDraftDtos;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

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

    /** 在原有乐观锁版本上更新，防止覆盖扫描期间人工保存的内容。 */
    record DraftVersion(String versionNo, Integer versionLock) {}

    DraftVersion findWritableDraft(@Param("id") Long id, @Param("systemId") Long systemId,
                                   @Param("userId") Long userId);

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
     * @param skippedCount 被判定为非组件文件而跳过的数量
     * @param errorMessage 错误摘要
     * @param userId 系统操作用户
     * @return 受影响行数
     */
    int insertLog(@Param("systemId") Long systemId,
                  @Param("commitId") String commitId,
                  @Param("status") String status,
                  @Param("componentCount") int componentCount,
                  @Param("skippedCount") int skippedCount,
                  @Param("errorMessage") String errorMessage,
                  @Param("userId") Long userId);

    /**
     * description : 统计扫描日志条数
     *
     * @param departmentId 部门主键，null 表示不限制（管理员）
     * @return 日志条数
     */
    long countLogs(@Param("departmentId") Long departmentId);

    /**
     * description : 分页查询扫描日志
     *
     * @param departmentId 部门主键，null 表示不限制（管理员）
     * @param offset 起始行号
     * @param pageSize 每页条数
     * @return 日志列表
     */
    List<AutoDraftDtos.LogItem> findLogs(@Param("departmentId") Long departmentId,
                                         @Param("offset") int offset,
                                         @Param("pageSize") int pageSize);
}
