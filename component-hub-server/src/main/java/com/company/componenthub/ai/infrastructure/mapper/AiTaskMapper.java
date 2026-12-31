package com.company.componenthub.ai.infrastructure.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * description : AI 组件解析任务、来源和结果的数据访问接口
 */
@Mapper
public interface AiTaskMapper {

    /**
     * description : 从 Oracle 序列取得任务主键
     *
     * @return 非空任务主键
     */
    Long nextTaskId();

    /**
     * description : 新增解析任务并显式写入主键
     *
     * @param id 任务主键
     * @param sourceType 来源类型
     * @param systemId 系统主键
     * @param componentType 组件类型
     * @param entryPath 入口路径
     * @param branch 分支
     * @param guidance 引导说明
     * @param fileId 文件主键
     * @param modelName 模型名称
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insertTask(@Param("id") Long id, @Param("sourceType") String sourceType,
                   @Param("systemId") Long systemId, @Param("componentType") String componentType,
                   @Param("entryPath") String entryPath, @Param("branch") String branch,
                   @Param("guidance") String guidance, @Param("fileId") Long fileId,
                   @Param("modelName") String modelName, @Param("userId") Long userId);

    /**
     * description : 查询任务
     *
     * @param id 任务主键
     * @return 任务投影
     */
    AiTaskRow findTask(@Param("id") Long id);

    java.util.List<AiTaskRow> recent(@Param("userId") Long userId);

    /**
     * description : 查询任务生成结果及来源摘要
     *
     * @param taskId 任务主键
     * @return 结果投影
     */
    AiResultRow findResult(@Param("taskId") Long taskId);

    /**
     * description : 取消待执行或执行中的任务
     *
     * @param id 任务主键
     * @param userId 操作用户
     * @return 受影响行数
     */
    int cancel(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * description : 将待执行任务切换为执行中
     *
     * @param id 任务主键
     * @param stage 阶段
     * @param progress 进度
     * @return 受影响行数
     */
    int start(@Param("id") Long id, @Param("stage") String stage, @Param("progress") int progress);

    /**
     * description : 更新执行中任务进度
     *
     * @param id 任务主键
     * @param stage 阶段
     * @param progress 进度
     * @return 受影响行数
     */
    int updateProgress(@Param("id") Long id, @Param("stage") String stage, @Param("progress") int progress);

    /**
     * description : 保存 AI 解析结果并显式写入结果主键
     *
     * @param taskId 任务主键
     * @param resultJson 草稿 JSON
     * @param confidence 置信度
     * @param warningsJson 警告 JSON
     * @param mode 生成模式
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insertResult(@Param("taskId") Long taskId, @Param("resultJson") String resultJson,
                     @Param("confidence") BigDecimal confidence, @Param("warningsJson") String warningsJson,
                     @Param("mode") String mode, @Param("userId") Long userId);

    /**
     * description : 完成任务
     *
     * @param id 任务主键
     * @param modelName 最终模型名称
     * @param userId 操作用户
     * @return 受影响行数
     */
    int complete(@Param("id") Long id, @Param("modelName") String modelName, @Param("userId") Long userId);

    /**
     * description : 标记任务失败
     *
     * @param id 任务主键
     * @param errorCode 错误码
     * @param errorMessage 错误信息
     * @return 受影响行数
     */
    int fail(@Param("id") Long id, @Param("errorCode") String errorCode,
             @Param("errorMessage") String errorMessage);

    /**
     * description : 保存解析来源并显式写入来源主键
     *
     * @param taskId 任务主键
     * @param summary 来源摘要
     * @param commitId 提交号
     * @param fileId 文件主键
     * @param contextHash 上下文摘要
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insertSource(@Param("taskId") Long taskId, @Param("summary") String summary,
                     @Param("commitId") String commitId, @Param("fileId") Long fileId,
                     @Param("contextHash") String contextHash, @Param("userId") Long userId);

    /**
     * description : 查询任务状态
     *
     * @param id 任务主键
     * @return 状态，不存在时返回 null
     */
    String findStatus(@Param("id") Long id);

    /**
     * description : AI 任务持久化投影
     *
     * @param id 主键
     * @param sourceType 来源类型
     * @param status 状态
     * @param stage 阶段
     * @param progress 进度
     * @param systemId 系统主键
     * @param componentType 组件类型
     * @param entryPath 入口路径
     * @param modelName 模型名称
     * @param errorCode 错误码
     * @param errorMessage 错误信息
     * @param createdBy 创建人
     * @param createdAt 创建时间
     * @param updatedAt 更新时间
     */
    record AiTaskRow(Long id, String sourceType, String status, String stage, Integer progress, Long systemId,
                     String componentType, String entryPath, String modelName, String errorCode,
                     String errorMessage, Long createdBy, LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    /**
     * description : AI 结果持久化投影
     *
     * @param resultJson 草稿 JSON
     * @param confidence 置信度
     * @param warningsJson 警告 JSON
     * @param generationMode 生成模式
     * @param sourceSummary 来源摘要
     */
    record AiResultRow(String resultJson, BigDecimal confidence, String warningsJson,
                       String generationMode, String sourceSummary) {
    }
}
