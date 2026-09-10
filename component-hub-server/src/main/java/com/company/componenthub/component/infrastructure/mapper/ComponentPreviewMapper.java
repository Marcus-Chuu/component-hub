package com.company.componenthub.component.infrastructure.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * description : 组件动态预览源码包的数据访问接口
 */
@Mapper
public interface ComponentPreviewMapper {

    /**
     * description : 查询组件动态预览数据
     *
     * @param componentId 组件主键
     * @return 预览持久化投影
     */
    PreviewRow findByComponentId(@Param("componentId") Long componentId);

    /**
     * description : 更新组件动态预览数据
     *
     * @param componentId 组件主键
     * @param entryFile Vue 入口文件
     * @param filesJson 源码包 JSON
     * @param defaultSlot 默认插槽
     * @param warningsJson 警告 JSON
     * @param userId 操作用户
     * @return 受影响行数
     */
    int update(@Param("componentId") Long componentId,
               @Param("entryFile") String entryFile,
               @Param("filesJson") String filesJson,
               @Param("defaultSlot") String defaultSlot,
               @Param("warningsJson") String warningsJson,
               @Param("userId") Long userId);

    /**
     * description : 新增组件动态预览数据
     *
     * @param componentId 组件主键
     * @param entryFile Vue 入口文件
     * @param filesJson 源码包 JSON
     * @param defaultSlot 默认插槽
     * @param warningsJson 警告 JSON
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insert(@Param("componentId") Long componentId,
               @Param("entryFile") String entryFile,
               @Param("filesJson") String filesJson,
               @Param("defaultSlot") String defaultSlot,
               @Param("warningsJson") String warningsJson,
               @Param("userId") Long userId);

    /**
     * description : 动态预览持久化投影
     *
     * @param entryFile 入口文件
     * @param filesJson 源码包 JSON
     * @param defaultSlot 默认插槽
     * @param warningsJson 警告 JSON
     */
    record PreviewRow(String entryFile, String filesJson, String defaultSlot, String warningsJson) {
    }
}
