package com.company.componenthub.file.application;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.file.infrastructure.mapper.FileObjectMapper;
import com.company.componenthub.file.infrastructure.storage.FileStorageService;
import com.company.componenthub.file.infrastructure.storage.LocalFileStorageService;
import org.apache.tika.Tika;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import java.util.Set;

/**
 * description : 文件对象应用服务，负责文件校验、元数据持久化和存储策略编排
 */
@Service
public class FileObjectService {
    /**
     * 图片文件扩展名
     */
    private static final Set<String> IMAGE_EXTENSIONS = Set.of("jpg", "jpeg", "png", "webp", "gif");

    /**
     * 图片 MIME 类型
     */
    private static final Set<String> IMAGE_MIMES = Set.of("image/jpeg", "image/png", "image/webp", "image/gif");

    /**
     * AI 解析允许的文件扩展名
     */
    private static final Set<String> AI_EXTENSIONS = Set.of(
            "md", "txt", "doc", "docx", "pdf", "json", "vue", "ts", "tsx", "js", "jsx");

    /**
     * 文件元数据访问
     */
    private final FileObjectMapper fileObjectMapper;

    /**
     * 本地文件存储策略
     */
    private final LocalFileStorageService storage;

    /**
     * 当前用户
     */
    private final CurrentUser currentUser;

    /**
     * 文件类型嗅探器
     */
    private final Tika tika = new Tika();

    /**
     * description : 创建文件对象应用服务
     *
     * @param fileObjectMapper 文件元数据访问接口
     * @param storage 本地文件存储策略
     * @param currentUser 当前登录用户组件
     */
    public FileObjectService(FileObjectMapper fileObjectMapper,
                             LocalFileStorageService storage,
                             CurrentUser currentUser) {
        this.fileObjectMapper = fileObjectMapper;
        this.storage = storage;
        this.currentUser = currentUser;
    }

    /**
     * description : 上传并登记组件图片
     *
     * @param file 图片文件
     * @return 文件信息
     */
    @Transactional
    public FileItem uploadImage(MultipartFile file) {
        return save(file, "IMAGE", 5L * 1024 * 1024, IMAGE_EXTENSIONS, IMAGE_MIMES, "ACTIVE");
    }

    /**
     * description : 上传并登记 AI 解析源文件
     *
     * @param file 解析源文件
     * @return 文件信息
     */
    @Transactional
    public FileItem uploadAiSource(MultipartFile file) {
        return save(file, "AI_SOURCE", 10L * 1024 * 1024, AI_EXTENSIONS, null, "TEMPORARY");
    }

    /**
     * description : 查询可下载文件及响应元数据
     *
     * @param id 文件主键
     * @return 下载对象
     */
    @Transactional(readOnly = true)
    public Download download(Long id) {
        FileObjectMapper.DownloadRow row = fileObjectMapper.findDownload(id);
        if (row == null) {
            throw new BusinessException("FILE_404", "文件不存在");
        }
        return new Download(new FileSystemResource(storage.resolve(row.storageKey())),
                row.originalName(), row.mimeType());
    }

    /**
     * description : 读取 AI 解析源文件的全部内容
     *
     * @param id 文件主键
     * @return 文件字节数组
     */
    @Transactional(readOnly = true)
    public byte[] content(Long id) {
        try {
            return Files.readAllBytes(download(id).resource().getFile().toPath());
        } catch (IOException exception) {
            throw new BusinessException("FILE_READ", "文件读取失败");
        }
    }

    /**
     * description : 删除未被组件引用的文件
     *
     * @param id 文件主键
     */
    @Transactional
    public void delete(Long id) {
        CurrentUser.UserIdentity user = currentUser.required();
        if (fileObjectMapper.countImageReferences(id) > 0) {
            throw new BusinessException("FILE_409", "文件正在被组件使用，不能删除");
        }
        String storageKey = fileObjectMapper.findStorageKey(id);
        if (storageKey == null) {
            throw new BusinessException("FILE_404", "文件不存在");
        }
        fileObjectMapper.markDeleted(id, user.id());
        storage.delete(storageKey);
    }

    /**
     * description : 校验文件并通过存储策略保存，同时登记数据库元数据
     *
     * @param file 上传文件
     * @param fileType 业务文件类型
     * @param maxBytes 最大字节数
     * @param extensions 允许的扩展名
     * @param allowedMimes 允许的内容类型；为空表示不限制
     * @param status 初始状态
     * @return 文件信息
     */
    private FileItem save(MultipartFile file,
                          String fileType,
                          long maxBytes,
                          Set<String> extensions,
                          Set<String> allowedMimes,
                          String status) {
        CurrentUser.UserIdentity user = currentUser.required();
        validateBasic(file, maxBytes, extensions);
        String originalName = file.getOriginalFilename() == null ? "upload" : file.getOriginalFilename();
        FileStorageService.StoredFile stored = null;
        try {
            byte[] bytes = file.getBytes();
            String detectedMime = tika.detect(bytes, originalName).toLowerCase(Locale.ROOT);
            validateMime(detectedMime, allowedMimes);
            stored = storage.save(new FileStorageService.FileUpload(originalName, detectedMime, bytes, fileType));
            Long id = fileObjectMapper.nextId();
            fileObjectMapper.insert(id, stored.storageKey(), stored.originalName(), stored.mimeType(),
                    stored.sizeBytes(), stored.sha256(), fileType, status, user.id());
            return new FileItem(id, stored.originalName(), stored.mimeType(), stored.sizeBytes(),
                    "/api/public/files/images/" + id);
        } catch (IOException exception) {
            cleanupStoredFile(stored);
            throw new BusinessException("FILE_READ", "读取上传文件失败");
        } catch (RuntimeException exception) {
            cleanupStoredFile(stored);
            throw exception;
        }
    }

    /**
     * description : 校验文件是否为空、大小和扩展名
     *
     * @param file 上传文件
     * @param maxBytes 最大字节数
     * @param extensions 允许扩展名
     */
    private void validateBasic(MultipartFile file, long maxBytes, Set<String> extensions) {
        if (file.isEmpty()) {
            throw new BusinessException("FILE_EMPTY", "请选择文件");
        }
        if (file.getSize() > maxBytes) {
            throw new BusinessException("FILE_SIZE", "文件大小超过限制");
        }
        String originalName = file.getOriginalFilename() == null ? "upload" : file.getOriginalFilename();
        if (!extensions.contains(extension(originalName))) {
            throw new BusinessException("FILE_TYPE", "文件扩展名不受支持");
        }
    }

    /**
     * description : 校验检测到的 MIME 类型
     *
     * @param detectedMime 实际类型
     * @param allowedMimes 允许类型
     */
    private void validateMime(String detectedMime, Set<String> allowedMimes) {
        if (allowedMimes != null && !allowedMimes.contains(detectedMime)) {
            throw new BusinessException("FILE_TYPE", "文件内容与图片类型不匹配");
        }
    }

    /**
     * description : 数据库登记失败时清理已保存的物理文件
     *
     * @param stored 已保存文件
     */
    private void cleanupStoredFile(FileStorageService.StoredFile stored) {
        if (stored != null) {
            storage.delete(stored.storageKey());
        }
    }

    /**
     * description : 提取小写文件扩展名
     *
     * @param name 文件名
     * @return 扩展名
     */
    private String extension(String name) {
        int index = name.lastIndexOf('.');
        return index < 0 ? "" : name.substring(index + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * description : 文件上传响应
     *
     * @param id 主键
     * @param originalName 原始文件名
     * @param mimeType 内容类型
     * @param sizeBytes 字节数
     * @param url 访问地址
     */
    public record FileItem(Long id, String originalName, String mimeType, long sizeBytes, String url) {
    }

    /**
     * description : 文件下载响应
     *
     * @param resource 文件资源
     * @param originalName 原始文件名
     * @param mimeType 内容类型
     */
    public record Download(Resource resource, String originalName, String mimeType) {

        /**
         * description : 将保存的 MIME 文本转换为 Spring MediaType
         *
         * @return 响应媒体类型
         */
        public MediaType mediaType() {
            try {
                return MediaType.parseMediaType(mimeType);
            } catch (Exception ignored) {
                return MediaType.APPLICATION_OCTET_STREAM;
            }
        }
    }
}
