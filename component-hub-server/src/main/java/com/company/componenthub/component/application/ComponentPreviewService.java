package com.company.componenthub.component.application;

import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.component.dto.CatalogDtos;
import com.company.componenthub.component.infrastructure.mapper.ComponentPreviewMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * description : 组件动态预览应用服务，负责源码包校验、JSON 编解码和新增或更新编排
 */
@Service
public class ComponentPreviewService {
    /**
     * 预览包最大文件数（含服务端打包的第三方依赖）
     */
    private static final int MAX_FILES = 40;

    /**
     * 预览包最大总字节数（含服务端打包的第三方依赖）
     */
    private static final int MAX_TOTAL_BYTES = 4 * 1024 * 1024;

    /**
     * 预览数据访问
     */
    private final ComponentPreviewMapper previewMapper;

    /**
     * JSON 序列化器
     */
    private final ObjectMapper objectMapper;

    /**
     * description : 创建动态预览应用服务
     *
     * @param previewMapper 预览数据访问接口
     * @param objectMapper JSON 编解码器
     */
    public ComponentPreviewService(ComponentPreviewMapper previewMapper, ObjectMapper objectMapper) {
        this.previewMapper = previewMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * description : 查询并解码组件动态预览数据
     *
     * @param componentId 组件主键
     * @return 动态预览；无数据时返回 null
     */
    public CatalogDtos.ComponentPreview find(Long componentId) {
        ComponentPreviewMapper.PreviewRow row = previewMapper.findByComponentId(componentId);
        return row == null ? null : decode(row);
    }

    /**
     * description : 校验并保存组件动态预览数据
     *
     * @param componentId 组件主键
     * @param preview 预览对象
     * @param userId 操作用户
     */
    public void save(Long componentId, CatalogDtos.ComponentPreview preview, Long userId) {
        if (preview == null) {
            return;
        }
        validate(preview);
        try {
            String filesJson = objectMapper.writeValueAsString(preview.files());
            String warningsJson = objectMapper.writeValueAsString(preview.warnings());
            int updated = previewMapper.update(componentId, preview.entryFile(), filesJson,
                    preview.defaultSlot(), warningsJson, userId);
            if (updated == 0) {
                previewMapper.insert(componentId, preview.entryFile(), filesJson,
                        preview.defaultSlot(), warningsJson, userId);
            }
        } catch (JsonProcessingException exception) {
            throw new BusinessException("PREVIEW_JSON", "动态预览源码保存失败");
        }
    }

    /**
     * description : 将预览持久化投影解码为接口 DTO
     *
     * @param row 持久化投影
     * @return 动态预览对象
     */
    private CatalogDtos.ComponentPreview decode(ComponentPreviewMapper.PreviewRow row) {
        try {
            LinkedHashMap<String, String> files = objectMapper.readValue(row.filesJson(),
                    new TypeReference<LinkedHashMap<String, String>>() { });
            List<String> warnings = row.warningsJson() == null || row.warningsJson().isBlank()
                    ? List.of()
                    : objectMapper.readValue(row.warningsJson(), new TypeReference<List<String>>() { });
            return new CatalogDtos.ComponentPreview(row.entryFile(), files, row.defaultSlot(), warnings);
        } catch (JsonProcessingException exception) {
            throw new BusinessException("PREVIEW_JSON", "动态预览源码读取失败");
        }
    }

    /**
     * description : 校验入口文件、文件数量和源码包大小
     *
     * @param preview 动态预览对象
     */
    private void validate(CatalogDtos.ComponentPreview preview) {
        if (preview.entryFile() == null
                || !preview.entryFile().toLowerCase(java.util.Locale.ROOT).matches(".+\\.(vue|jsx|tsx)")
                || !preview.files().containsKey(preview.entryFile())) {
            throw new BusinessException("PREVIEW_ENTRY", "动态预览入口必须是源码包中的 Vue、JSX 或 TSX 文件");
        }
        if (preview.files().size() > MAX_FILES) {
            throw new BusinessException("PREVIEW_FILES", "动态预览关联文件不能超过 " + MAX_FILES + " 个");
        }
        int totalBytes = preview.files().entrySet().stream()
                .mapToInt(item -> item.getKey().getBytes(StandardCharsets.UTF_8).length
                        + item.getValue().getBytes(StandardCharsets.UTF_8).length)
                .sum();
        if (totalBytes > MAX_TOTAL_BYTES) {
            throw new BusinessException("PREVIEW_SIZE", "动态预览源码包不能超过 " + (MAX_TOTAL_BYTES / 1024 / 1024) + " MB");
        }
    }
}
