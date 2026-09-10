package com.company.componenthub.file.infrastructure.storage;

import com.company.componenthub.common.error.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.UUID;

/**
 * description : 基于本地磁盘的文件存储策略实现
 */
@Service
public class LocalFileStorageService implements FileStorageService {
    /**
     * 文件存储根目录
     */
    private final Path root;

    /**
     * description : 根据配置创建本地文件存储
     *
     * @param uploadDir 文件根目录
     */
    public LocalFileStorageService(@Value("${component-hub.storage.upload-dir}") String uploadDir) {
        this.root = Path.of(uploadDir).toAbsolutePath().normalize();
    }

    /**
     * description : 将文件保存到按日期划分的安全目录
     *
     * @param upload 文件上传对象
     * @return 存储结果
     */
    @Override
    public StoredFile save(FileUpload upload) {
        try {
            LocalDate now = LocalDate.now();
            String extension = extension(upload.originalName());
            String storageKey = "%04d/%02d/%s%s".formatted(
                    now.getYear(), now.getMonthValue(), UUID.randomUUID(), extension);
            Path target = resolve(storageKey);
            Files.createDirectories(target.getParent());
            Files.write(target, upload.content());
            return new StoredFile(storageKey, upload.originalName(), upload.mimeType(), upload.content().length,
                    sha256(upload.content()));
        } catch (IOException exception) {
            throw new BusinessException("FILE_SAVE", "文件保存失败");
        }
    }

    /**
     * description : 删除指定存储键对应的本地文件
     *
     * @param storageKey 存储键
     */
    @Override
    public void delete(String storageKey) {
        try {
            Files.deleteIfExists(resolve(storageKey));
        } catch (IOException exception) {
            throw new BusinessException("FILE_DELETE", "文件删除失败");
        }
    }

    /**
     * description : 将存储键解析为受根目录约束的绝对路径
     *
     * @param storageKey 存储键
     * @return 安全文件路径
     */
    public Path resolve(String storageKey) {
        Path target = root.resolve(storageKey).normalize();
        if (!target.startsWith(root)) {
            throw new BusinessException("FILE_PATH", "文件路径不安全");
        }
        return target;
    }

    /**
     * description : 获取文件扩展名
     *
     * @param name 文件名
     * @return 带点扩展名
     */
    private String extension(String name) {
        int index = name == null ? -1 : name.lastIndexOf('.');
        return index < 0 ? "" : name.substring(index).toLowerCase();
    }

    /**
     * description : 计算文件 SHA-256 摘要
     *
     * @param content 文件内容
     * @return 十六进制摘要
     */
    private String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
