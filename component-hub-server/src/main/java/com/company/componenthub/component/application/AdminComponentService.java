package com.company.componenthub.component.application;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.component.dto.AdminComponentDtos;
import com.company.componenthub.component.infrastructure.mapper.AdminComponentMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * description : 后台组件维护应用服务，负责权限、校验、事务和组件聚合保存编排
 */
@Service
public class AdminComponentService {
    /**
     * 组件数据访问
     */
    private final AdminComponentMapper componentMapper;

    /**
     * 当前用户
     */
    private final CurrentUser currentUser;

    /**
     * 审计服务
     */
    private final AuditService auditService;

    /**
     * 预览服务
     */
    private final ComponentPreviewService previewService;

    /**
     * description : 创建组件维护应用服务
     *
     * @param componentMapper 组件数据访问接口
     * @param currentUser 当前用户服务
     * @param auditService 审计服务
     * @param previewService 动态预览服务
     */
    public AdminComponentService(AdminComponentMapper componentMapper, CurrentUser currentUser,
                                 AuditService auditService, ComponentPreviewService previewService) {
        this.componentMapper = componentMapper;
        this.currentUser = currentUser;
        this.auditService = auditService;
        this.previewService = previewService;
    }

    /**
     * description : 查询当前用户权限范围内的组件列表
     *
     * @param keyword 名称或编码关键字
     * @param status 状态
     * @return 组件列表
     */
    @Transactional(readOnly = true)
    public List<AdminComponentDtos.ListItem> list(String keyword, String status) {
        CurrentUser.UserIdentity user = currentUser.required();
        return componentMapper.findList(user.admin(), user.departmentId(), upperOrNull(keyword), upperOrNull(status));
    }

    /**
     * description : 查询组件编辑详情并校验部门权限
     *
     * @param id 组件主键
     * @return 编辑详情
     */
    @Transactional(readOnly = true)
    public AdminComponentDtos.EditDetail detail(Long id) {
        CurrentUser.UserIdentity user = currentUser.required();
        AdminComponentMapper.ComponentRow row = requiredComponent(id);
        assertScope(user, row.departmentId());
        return assemble(row);
    }

    /**
     * description : 使用当前用户创建组件草稿
     *
     * @param request 聚合保存请求
     * @return 保存结果
     */
    @Transactional
    public AdminComponentDtos.SaveResponse create(AdminComponentDtos.SaveRequest request) {
        return create(request, currentUser.required());
    }

    /**
     * description : 使用指定身份创建组件草稿，供内部流程复用
     *
     * @param request 聚合保存请求
     * @param user 操作用户
     * @return 保存结果
     */
    @Transactional
    public AdminComponentDtos.SaveResponse create(AdminComponentDtos.SaveRequest request,
                                                   CurrentUser.UserIdentity user) {
        AdminComponentDtos.BasicInfo info = normalizedInfo(request.basicInfo(), user);
        validateDraft(info);
        validateRelations(info, user);
        Long id = componentMapper.nextComponentId();
        if (id == null) throw new IllegalStateException("Oracle 组件主键序列未返回值");
        try {
            componentMapper.insertComponent(id, info, searchText(info), user.id());
        } catch (DuplicateKeyException exception) {
            throw new BusinessException("COMPONENT_409", "组件英文名已经存在");
        }
        saveChildren(id, request, user.id());
        AdminComponentDtos.SaveResponse response = response(id);
        auditService.success(user.id(), "COMPONENT_CREATE", "COMPONENT", id, info.code());
        return response;
    }

    /**
     * description : 使用当前用户更新组件聚合
     *
     * @param id 组件主键
     * @param request 聚合保存请求
     * @return 保存结果
     */
    @Transactional
    public AdminComponentDtos.SaveResponse update(Long id, AdminComponentDtos.SaveRequest request) {
        return update(id, request, currentUser.required());
    }

    /**
     * description : 使用指定身份更新组件并校验乐观锁
     *
     * @param id 组件主键
     * @param request 保存请求
     * @param user 操作用户
     * @return 保存结果
     */
    @Transactional
    public AdminComponentDtos.SaveResponse update(Long id, AdminComponentDtos.SaveRequest request,
                                                   CurrentUser.UserIdentity user) {
        AdminComponentMapper.ComponentRow existing = requiredComponent(id);
        assertScope(user, existing.departmentId());
        AdminComponentDtos.BasicInfo info = normalizedInfo(request.basicInfo(), user);
        validateDraft(info);
        validateRelations(info, user);
        int version = request.versionLock() == null ? existing.versionLock() : request.versionLock();
        int changed;
        try {
            changed = componentMapper.updateComponent(id, info, searchText(info), user.id(), version);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException("COMPONENT_409", "组件英文名已经存在");
        }
        if (changed == 0) throw new BusinessException("COMPONENT_409", "组件已被其他人修改，请刷新后重试");
        saveChildren(id, request, user.id());
        AdminComponentDtos.SaveResponse response = response(id);
        auditService.success(user.id(), "COMPONENT_UPDATE", "COMPONENT", id, info.code());
        return response;
    }

    /**
     * description : 校验发布必填项并发布组件
     *
     * @param id 组件主键
     * @param request 发布请求
     * @return 发布结果
     */
    @Transactional
    public AdminComponentDtos.SaveResponse publish(Long id, AdminComponentDtos.PublishRequest request) {
        CurrentUser.UserIdentity user = currentUser.required();
        AdminComponentMapper.ComponentRow row = requiredComponent(id);
        assertScope(user, row.departmentId());
        require(row.categoryId(), "请选择组件分类");
        require(row.systemId(), "请选择所属系统");
        require(row.departmentId(), "请选择所属部门");
        require(row.versionNo(), "请填写版本号");
        require(row.maintainerName(), "请填写维护人");
        if (componentMapper.publish(id, user.id(), request.versionLock()) == 0) {
            throw new BusinessException("COMPONENT_409", "组件已被其他人修改，请刷新后重试");
        }
        AdminComponentDtos.SaveResponse response = response(id);
        auditService.success(user.id(), "COMPONENT_PUBLISH", "COMPONENT", id, response.code());
        return response;
    }

    /**
     * description : 逻辑删除组件
     *
     * @param id 组件主键
     */
    @Transactional
    public void delete(Long id) {
        CurrentUser.UserIdentity user = currentUser.required();
        AdminComponentMapper.ComponentRow row = requiredComponent(id);
        assertScope(user, row.departmentId());
        componentMapper.logicalDelete(id, user.id());
        auditService.success(user.id(), "COMPONENT_DELETE", "COMPONENT", id, row.code());
    }

    /**
     * description : 组装组件聚合详情
     *
     * @param row 组件主记录
     * @return 编辑详情
     */
    private AdminComponentDtos.EditDetail assemble(AdminComponentMapper.ComponentRow row) {
        Long id = row.id();
        AdminComponentDtos.BasicInfo info = new AdminComponentDtos.BasicInfo(
                row.name(), row.code(), row.componentType(), row.categoryId(), row.systemId(), row.departmentId(),
                row.maintainerName(), row.versionNo(), componentMapper.findTags(id), row.summary(), row.usageGuide(),
                row.accessibilityGuide(), row.compatibilityGuide());
        return new AdminComponentDtos.EditDetail(id, row.status(), row.versionLock(), info,
                componentMapper.findProps(id), componentMapper.findEvents(id), componentMapper.findSlots(id),
                componentMapper.findMethods(id), componentMapper.findCssVariables(id),
                componentMapper.findDependencies(id), componentMapper.findExamples(id), componentMapper.findImages(id),
                previewService.find(id));
    }

    /**
     * description : 全量替换结构化文档、标签、图片和预览
     *
     * @param componentId 组件主键
     * @param request 保存请求
     * @param userId 操作用户
     */
    private void saveChildren(Long componentId, AdminComponentDtos.SaveRequest request, Long userId) {
        componentMapper.deleteChildren(componentId);
        saveProps(componentId, request.props(), userId);
        saveEvents(componentId, request.events(), userId);
        saveSlots(componentId, request.slots(), userId);
        saveMethods(componentId, request.methods(), userId);
        saveCssVariables(componentId, request.cssVariables(), userId);
        saveDependencies(componentId, request.dependencies(), userId);
        saveExamples(componentId, request.examples(), userId);
        saveTags(componentId, request.basicInfo().tags(), userId);
        saveImages(componentId, request.imageIds(), userId);
        previewService.save(componentId, request.preview(), userId);
    }

    /**
     * description : 保存 Attributes
     *
     * @param componentId 组件主键
     * @param items 属性项
     * @param userId 操作用户
     */
    private void saveProps(Long componentId, List<AdminComponentDtos.PropItem> items, Long userId) {
        List<AdminComponentDtos.PropItem> values = items == null ? List.of() : items;
        for (int i = 0; i < values.size(); i++) {
            AdminComponentDtos.PropItem item = values.get(i);
            if (!blank(item.name())) componentMapper.insertProp(componentId, item, sortNo(item.sortNo(), i), userId);
        }
    }

    /**
     * description : 保存 Events
     *
     * @param componentId 组件主键
     * @param items 事件项
     * @param userId 操作用户
     */
    private void saveEvents(Long componentId, List<AdminComponentDtos.EventItem> items, Long userId) {
        List<AdminComponentDtos.EventItem> values = items == null ? List.of() : items;
        for (int i = 0; i < values.size(); i++) {
            AdminComponentDtos.EventItem item = values.get(i);
            if (!blank(item.name())) componentMapper.insertEvent(componentId, item, sortNo(item.sortNo(), i), userId);
        }
    }

    /**
     * description : 保存 Slots
     *
     * @param componentId 组件主键
     * @param items 插槽项
     * @param userId 操作用户
     */
    private void saveSlots(Long componentId, List<AdminComponentDtos.SlotItem> items, Long userId) {
        List<AdminComponentDtos.SlotItem> values = items == null ? List.of() : items;
        for (int i = 0; i < values.size(); i++) {
            AdminComponentDtos.SlotItem item = values.get(i);
            if (!blank(item.name())) componentMapper.insertSlot(componentId, item, sortNo(item.sortNo(), i), userId);
        }
    }

    /**
     * description : 保存 Methods
     *
     * @param componentId 组件主键
     * @param items 方法项
     * @param userId 操作用户
     */
    private void saveMethods(Long componentId, List<AdminComponentDtos.MethodItem> items, Long userId) {
        List<AdminComponentDtos.MethodItem> values = items == null ? List.of() : items;
        for (int i = 0; i < values.size(); i++) {
            AdminComponentDtos.MethodItem item = values.get(i);
            if (!blank(item.name())) componentMapper.insertMethod(componentId, item, sortNo(item.sortNo(), i), userId);
        }
    }

    /**
     * description : 保存 CSS Variables
     *
     * @param componentId 组件主键
     * @param items CSS 变量项
     * @param userId 操作用户
     */
    private void saveCssVariables(Long componentId, List<AdminComponentDtos.CssVariableItem> items, Long userId) {
        List<AdminComponentDtos.CssVariableItem> values = items == null ? List.of() : items;
        for (int i = 0; i < values.size(); i++) {
            AdminComponentDtos.CssVariableItem item = values.get(i);
            if (!blank(item.name())) componentMapper.insertCssVariable(componentId, item, sortNo(item.sortNo(), i), userId);
        }
    }

    /**
     * description : 保存 Dependencies
     *
     * @param componentId 组件主键
     * @param items 依赖项
     * @param userId 操作用户
     */
    private void saveDependencies(Long componentId, List<AdminComponentDtos.DependencyItem> items, Long userId) {
        List<AdminComponentDtos.DependencyItem> values = items == null ? List.of() : items;
        for (int i = 0; i < values.size(); i++) {
            AdminComponentDtos.DependencyItem item = values.get(i);
            if (blank(item.packageName())) continue;
            String dependencyType = defaultString(item.dependencyType(), "RUNTIME").toUpperCase();
            if (!List.of("RUNTIME", "PEER", "STYLE").contains(dependencyType)) {
                throw new BusinessException("DEPENDENCY_TYPE", "依赖类型仅支持 RUNTIME、PEER 或 STYLE");
            }
            componentMapper.insertDependency(componentId, item, dependencyType, sortNo(item.sortNo(), i), userId);
        }
    }

    /**
     * description : 保存 Examples
     *
     * @param componentId 组件主键
     * @param items 示例项
     * @param userId 操作用户
     */
    private void saveExamples(Long componentId, List<AdminComponentDtos.ExampleItem> items, Long userId) {
        List<AdminComponentDtos.ExampleItem> values = items == null ? List.of() : items;
        for (int i = 0; i < values.size(); i++) {
            AdminComponentDtos.ExampleItem item = values.get(i);
            if (blank(item.title()) || blank(item.sourceCode())) continue;
            componentMapper.insertExample(componentId, item, defaultString(item.framework(), "VUE3"),
                    sortNo(item.sortNo(), i), userId);
        }
    }

    /**
     * description : 去重后保存标签和关系
     *
     * @param componentId 组件主键
     * @param tags 标签
     * @param userId 操作用户
     */
    private void saveTags(Long componentId, List<String> tags, Long userId) {
        List<String> values = tags == null ? List.of() : tags.stream().filter(Objects::nonNull).map(String::trim)
                .filter(value -> !value.isBlank()).distinct().limit(20).toList();
        for (String tag : values) {
            componentMapper.mergeTag(tag, userId);
            componentMapper.insertTagRelation(componentId, tag, userId);
        }
    }

    /**
     * description : 校验后保存组件图片关系
     *
     * @param componentId 组件主键
     * @param imageIds 文件主键
     * @param userId 操作用户
     */
    private void saveImages(Long componentId, List<Long> imageIds, Long userId) {
        if (imageIds != null && imageIds.size() > 6) throw new BusinessException("IMAGE_LIMIT", "组件截图最多 6 张");
        List<Long> values = imageIds == null ? List.of() : imageIds.stream().filter(Objects::nonNull).distinct().toList();
        for (int i = 0; i < values.size(); i++) {
            int inserted = componentMapper.insertImage(componentId, values.get(i),
                    i == 0 ? "COVER" : "SCREENSHOT", (i + 1) * 10, userId);
            if (inserted == 0) throw new BusinessException("FILE_404", "上传图片不存在");
        }
    }

    /**
     * description : 按权限规范化组件基础信息
     *
     * @param info 原始信息
     * @param user 操作用户
     * @return 规范化信息
     */
    private AdminComponentDtos.BasicInfo normalizedInfo(AdminComponentDtos.BasicInfo info,
                                                         CurrentUser.UserIdentity user) {
        Long departmentId = user.admin() ? info.departmentId() : user.departmentId();
        return new AdminComponentDtos.BasicInfo(trim(info.name()), trim(info.code()),
                defaultString(info.componentType(), "BASE").toUpperCase(), info.categoryId(), info.systemId(),
                departmentId, user.admin() ? trim(info.maintainerName()) : user.name(),
                defaultString(info.versionNo(), "v0.1.0"), info.tags(), info.summary(), info.usageGuide(),
                info.accessibilityGuide(), info.compatibilityGuide());
    }

    /**
     * description : 校验草稿最小必填字段和枚举
     *
     * @param info 基础信息
     */
    private void validateDraft(AdminComponentDtos.BasicInfo info) {
        if (blank(info.name()) || blank(info.code())) {
            throw new BusinessException("COMPONENT_REQUIRED", "组件名称和英文名不能为空");
        }
        if (!info.code().matches("[A-Za-z][A-Za-z0-9_-]{0,127}")) {
            throw new BusinessException("COMPONENT_CODE", "组件英文名必须以字母开头，只能包含字母、数字、下划线和短横线");
        }
        if (!"BASE".equals(info.componentType()) && !"BUSINESS".equals(info.componentType())) {
            throw new BusinessException("COMPONENT_TYPE", "组件类型只能选择基础组件或业务组件");
        }
    }

    /**
     * description : 校验组件关联部门、系统和分类
     *
     * @param info 基础信息
     * @param user 操作用户
     */
    private void validateRelations(AdminComponentDtos.BasicInfo info, CurrentUser.UserIdentity user) {
        if (info.departmentId() == null) throw new BusinessException("DEPARTMENT_REQUIRED", "请选择所属部门");
        if (info.systemId() != null && componentMapper.countEnabledSystem(info.systemId(), info.departmentId()) == 0) {
            throw new BusinessException("SYSTEM_404", "所属系统不存在或不在当前部门");
        }
        if (info.categoryId() != null && componentMapper.countEnabledCategory(
                info.categoryId(), info.departmentId(), info.componentType()) == 0) {
            throw new BusinessException("CATEGORY_404", "组件分类不存在或不在当前部门");
        }
        if (!user.admin() && !Objects.equals(info.departmentId(), user.departmentId())) {
            throw new BusinessException("AUTH_403", "不能维护其他部门的组件");
        }
    }

    /**
     * description : 查询必需存在的组件
     *
     * @param id 组件主键
     * @return 组件主记录
     */
    private AdminComponentMapper.ComponentRow requiredComponent(Long id) {
        AdminComponentMapper.ComponentRow row = componentMapper.findComponent(id);
        if (row == null) throw new BusinessException("COMPONENT_404", "组件不存在");
        return row;
    }

    /**
     * description : 构造保存响应
     *
     * @param id 组件主键
     * @return 保存响应
     */
    private AdminComponentDtos.SaveResponse response(Long id) {
        AdminComponentMapper.ComponentRow row = requiredComponent(id);
        return new AdminComponentDtos.SaveResponse(id, row.code(), row.status(), row.versionLock());
    }

    /**
     * description : 校验部门访问范围
     *
     * @param user 当前用户
     * @param departmentId 部门主键
     */
    private void assertScope(CurrentUser.UserIdentity user, Long departmentId) {
        if (!user.admin() && !Objects.equals(user.departmentId(), departmentId)) {
            throw new BusinessException("AUTH_403", "不能访问其他部门的组件");
        }
    }

    /**
     * description : 校验发布必填值
     *
     * @param value 字段值
     * @param message 错误提示
     */
    private void require(Object value, String message) {
        if (value == null || value.toString().isBlank()) throw new BusinessException("PUBLISH_REQUIRED", message);
    }

    /**
     * description : 生成搜索冗余文本
     *
     * @param info 基础信息
     * @return 搜索文本
     */
    private String searchText(AdminComponentDtos.BasicInfo info) {
        return Stream.of(info.name(), info.code(), info.summary(), info.tags() == null ? "" : String.join(" ", info.tags()))
                .filter(Objects::nonNull).collect(Collectors.joining(" "));
    }

    /**
     * description : 生成默认排序号
     *
     * @param value 请求值
     * @param index 列表位置
     * @return 排序号
     */
    private Integer sortNo(Integer value, int index) {
        return value == null ? (index + 1) * 10 : value;
    }

    /**
     * description : 判断字符串是否为空白
     *
     * @param value 字符串
     * @return 判断结果
     */
    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * description : 去除首尾空白
     *
     * @param value 字符串
     * @return 处理结果
     */
    private String trim(String value) {
        return value == null ? null : value.trim();
    }

    /**
     * description : 空白时使用默认值
     *
     * @param value 原始值
     * @param fallback 默认值
     * @return 结果
     */
    private String defaultString(String value, String fallback) {
        return blank(value) ? fallback : value.trim();
    }

    /**
     * description : 转换为大写筛选条件
     *
     * @param value 原始值
     * @return 大写值或 null
     */
    private String upperOrNull(String value) {
        return blank(value) ? null : value.trim().toUpperCase();
    }
}
