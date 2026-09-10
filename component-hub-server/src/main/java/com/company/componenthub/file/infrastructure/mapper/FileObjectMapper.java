package com.company.componenthub.file.infrastructure.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * description : 文件元数据的数据访问接口
 */
@Mapper
public interface FileObjectMapper {

    /**
     * description : 获取 Oracle 11g 文件序列值
     *
     * @return 文件主键
     */
    Long nextId();

    /**
     * description : 新增文件元数据
     *
     * @param id 文件主键
     * @param storageKey 存储键
     * @param originalName 原始文件名
     * @param mimeType 内容类型
     * @param sizeBytes 文件字节数
     * @param sha256 内容摘要
     * @param fileType 文件业务类型
     * @param status 文件状态
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insert(@Param("id") Long id,
               @Param("storageKey") String storageKey,
               @Param("originalName") String originalName,
               @Param("mimeType") String mimeType,
               @Param("sizeBytes") long sizeBytes,
               @Param("sha256") String sha256,
               @Param("fileType") String fileType,
               @Param("status") String status,
               @Param("userId") Long userId);

    /**
     * description : 查询文件下载元数据
     *
     * @param id 文件主键
     * @return 下载元数据
     */
    DownloadRow findDownload(@Param("id") Long id);

    /**
     * description : 统计组件图片引用数量
     *
     * @param id 文件主键
     * @return 引用数量
     */
    int countImageReferences(@Param("id") Long id);

    /**
     * description : 查询文件存储键
     *
     * @param id 文件主键
     * @return 存储键
     */
    String findStorageKey(@Param("id") Long id);

    /**
     * description : 逻辑删除文件元数据
     *
     * @param id 文件主键
     * @param userId 操作用户
     * @return 受影响行数
     */
    int markDeleted(@Param("id") Long id, @Param("userId") Long userId);

    /**
     * description : 文件下载所需的持久化投影
     *
     * @param storageKey 存储键
     * @param originalName 原始文件名
     * @param mimeType 内容类型
     */
    record DownloadRow(String storageKey, String originalName, String mimeType) {
    }
}
