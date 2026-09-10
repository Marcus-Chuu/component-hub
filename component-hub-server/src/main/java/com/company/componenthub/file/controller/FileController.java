package com.company.componenthub.file.controller;

import com.company.componenthub.common.dto.ApiResponse;
import com.company.componenthub.file.application.FileObjectService;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

/**
 * description : 文件上传、删除和公开图片读取接口
 */
@RestController
public class FileController {
    /**
     * 文件对象服务
     */
    private final FileObjectService fileObjectService;

    /**
     * description : 创建文件接口控制器
     *
     * @param fileObjectService 文件应用服务
     */
    public FileController(FileObjectService fileObjectService) {
        this.fileObjectService = fileObjectService;
    }

    /**
     * description : 上传组件图片
     *
     * @param file 图片文件
     * @return 文件元数据
     */
    @PostMapping("/api/admin/files/images")
    public ApiResponse<FileObjectService.FileItem> uploadImage(@RequestPart("file") MultipartFile file) {
        return ApiResponse.success(fileObjectService.uploadImage(file));
    }

    /**
     * description : 删除未被引用的文件
     *
     * @param id 文件主键
     * @return 空成功响应
     */
    @DeleteMapping("/api/admin/files/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        fileObjectService.delete(id);
        return ApiResponse.success();
    }

    /**
     * description : 读取公开组件图片
     *
     * @param id 文件主键
     * @return 图片资源响应
     */
    @GetMapping("/api/public/files/images/{id}")
    public ResponseEntity<Resource> image(@PathVariable Long id) {
        FileObjectService.Download download = fileObjectService.download(id);
        return ResponseEntity.ok()
                .contentType(download.mediaType())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename(download.originalName(), StandardCharsets.UTF_8).build().toString())
                .body(download.resource());
    }
}
