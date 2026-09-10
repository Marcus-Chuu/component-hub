package com.company.componenthub.file.infrastructure.storage;

/**
 * description : 文件存储策略接口，屏蔽本地磁盘与后续对象存储实现差异
 */
public interface FileStorageService {

    /**
     * description : 保存文件内容
     *
     * @param upload 文件上传对象
     * @return 存储结果
     */
    StoredFile save(FileUpload upload);

    /**
     * description : 根据存储键删除文件
     *
     * @param storageKey 存储键
     */
    void delete(String storageKey);

    /**
     * description : 文件存储输入
     *
     * @param originalName 原始文件名
     * @param mimeType 内容类型
     * @param content 文件内容
     * @param fileType 业务类型
     */
    record FileUpload(String originalName, String mimeType, byte[] content, String fileType) {
    }

    /**
     * description : 文件存储结果
     *
     * @param storageKey 存储键
     * @param originalName 原始文件名
     * @param mimeType 内容类型
     * @param sizeBytes 字节数
     * @param sha256 摘要
     */
    record StoredFile(String storageKey, String originalName, String mimeType, long sizeBytes, String sha256) {
    }
}
