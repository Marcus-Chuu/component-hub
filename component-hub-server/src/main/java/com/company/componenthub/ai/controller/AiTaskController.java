package com.company.componenthub.ai.controller;

import com.company.componenthub.ai.dto.AiDtos;
import com.company.componenthub.ai.application.AiTaskService;
import com.company.componenthub.common.dto.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * description : AI 组件解析 HTTP 接口
 */
@RestController
@RequestMapping("/api/admin/ai/tasks")
public class AiTaskController {
    /**
     * AI 任务服务
     */
    private final AiTaskService service;

    /**
     * description : 创建控制器
     *
     * @param service AI 任务服务
     */
    public AiTaskController(AiTaskService service) {
        this.service = service;
    }

    /**
     * description : 查询可选模型配置
     *
     * @return 模型配置
     */
    @GetMapping("/config")
    public ApiResponse<AiDtos.AiConfig> config() {
        return ApiResponse.success(service.config());
    }

    @GetMapping
    public ApiResponse<java.util.List<AiDtos.TaskStatus>> recent() {
        return ApiResponse.success(service.recent());
    }

    @PostMapping("/{taskId}/retry")
    public ApiResponse<AiDtos.TaskCreated> retry(@PathVariable Long taskId) {
        return ApiResponse.success(service.retry(taskId));
    }

    /**
     * description : 创建仓库解析任务
     *
     * @param request 仓库任务参数
     * @return 新任务主键
     */
    @PostMapping("/repository")
    public ApiResponse<AiDtos.TaskCreated> repository(@Valid @RequestBody AiDtos.RepositoryTaskRequest request) {
        return ApiResponse.success(service.createRepositoryTask(request));
    }

    /** 上传组件文件，自动定位仓库入口并创建仓库解析任务。 */
    @PostMapping(value = "/repository/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<AiDtos.TaskCreated> repositoryUpload(@RequestParam Long systemId,
                                                          @RequestParam String componentType,
                                                          @RequestParam(required = false) String branch,
                                                          @RequestParam(required = false) String modelName,
                                                          @RequestParam(required = false) String guidance,
                                                          @RequestPart("file") MultipartFile file) {
        return ApiResponse.success(service.createRepositoryUploadTask(systemId, componentType, branch, modelName, guidance, file));
    }

    /**
     * description : 创建单文件解析任务
     *
     * @param systemId 系统主键
     * @param componentType 组件类型
     * @param modelName 模型
     * @param guidance 引导说明
     * @param file 文件
     * @return 新任务主键
     */
    @PostMapping(value = "/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<AiDtos.TaskCreated> file(@RequestParam(required = false) Long systemId,
                                                @RequestParam String componentType,
                                                @RequestParam(required = false) String modelName,
                                                @RequestParam(required = false) String guidance,
                                                @RequestPart("file") MultipartFile file) {
        return ApiResponse.success(service.createFileTask(systemId, componentType, modelName, guidance, file));
    }

    /**
     * description : 查询任务状态
     *
     * @param taskId 任务主键
     * @return 任务状态
     */
    @GetMapping("/{taskId}")
    public ApiResponse<AiDtos.TaskStatus> status(@PathVariable Long taskId) {
        return ApiResponse.success(service.status(taskId));
    }

    /**
     * description : 查询任务结果
     *
     * @param taskId 任务主键
     * @return 解析结果
     */
    @GetMapping("/{taskId}/result")
    public ApiResponse<AiDtos.TaskResult> result(@PathVariable Long taskId) {
        return ApiResponse.success(service.result(taskId));
    }

    /**
     * description : 订阅任务 SSE 事件
     *
     * @param taskId 任务主键
     * @return SSE 连接
     */
    @GetMapping(value = "/{taskId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@PathVariable Long taskId) {
        return service.subscribe(taskId);
    }

    /**
     * description : 取消任务
     *
     * @param taskId 任务主键
     * @return 成功响应
     */
    @PostMapping("/{taskId}/cancel")
    public ApiResponse<Void> cancel(@PathVariable Long taskId) {
        service.cancel(taskId);
        return ApiResponse.success();
    }
}
