package com.company.componenthub.category.application;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.category.dto.CategoryDtos;
import com.company.componenthub.category.infrastructure.mapper.CategoryMapper;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.common.error.BusinessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/**
 * description : 组件分类应用服务，负责数据权限、业务校验和事务编排
 */
@Service
public class CategoryService {
    /**
     * 分类数据访问
     */
    private final CategoryMapper categoryMapper;

    /**
     * 当前用户
     */
    private final CurrentUser currentUser;

    /**
     * 审计服务
     */
    private final AuditService auditService;

    /**
     * description : 创建组件分类应用服务
     *
     * @param categoryMapper 分类数据访问接口
     * @param currentUser 当前登录用户组件
     * @param auditService 审计服务
     */
    public CategoryService(CategoryMapper categoryMapper, CurrentUser currentUser, AuditService auditService) {
        this.categoryMapper = categoryMapper;
        this.currentUser = currentUser;
        this.auditService = auditService;
    }

    /**
     * description : 查询可用的分类名称，供 AI 生成草稿时作为闭集选项
     * 不带登录用户上下文，定时任务与 AI 解析都用它；只返回启用且未删除的分类
     *
     * @param componentType 组件类型
     * @param departmentId 限定部门，null 表示不限部门（管理员）
     * @return 去重后的分类名称
     */
    @Transactional(readOnly = true)
    public List<String> optionNames(String componentType, Long departmentId) {
        String type = normalizeType(componentType);
        List<CategoryDtos.CategoryItem> items = departmentId == null
                ? categoryMapper.findTree(true, null, null)
                : categoryMapper.findTree(false, departmentId, null);
        return items.stream()
                .filter(item -> item.enabled() && type.equals(item.componentType()))
                .map(CategoryDtos.CategoryItem::name)
                .filter(name -> name != null && !name.isBlank())
                .distinct()
                .toList();
    }

    /**
     * description : 按部门与类型把 AI 给出的分类名称解析为主键
     *
     * @param departmentId 所属部门
     * @param componentType 组件类型
     * @param name 分类名称
     * @return 分类主键，匹配不到时返回 null
     */
    @Transactional(readOnly = true)
    public Long resolveId(Long departmentId, String componentType, String name) {
        if (departmentId == null || name == null || name.isBlank()) return null;
        String type = normalizeType(componentType);
        String target = name.trim();
        return categoryMapper.findTree(false, departmentId, null).stream()
                .filter(item -> item.enabled() && type.equals(item.componentType()))
                .filter(item -> target.equalsIgnoreCase(item.name() == null ? "" : item.name().trim()))
                .map(CategoryDtos.CategoryItem::id)
                .findFirst()
                .orElse(null);
    }

    /**
     * description : 按当前用户的数据范围查询分类列表
     *
     * @param keyword 分类名称关键字
     * @return 分类列表
     */
    @Transactional(readOnly = true)
    public List<CategoryDtos.CategoryItem> tree(String keyword) {
        CurrentUser.UserIdentity user = currentUser.required();
        return categoryMapper.findTree(user.admin(), user.departmentId(), normalizeKeyword(keyword));
    }

    /**
     * description : 新增组件分类并返回完整分类信息
     *
     * @param request 分类保存参数
     * @return 新增的分类
     */
    @Transactional
    public CategoryDtos.CategoryItem create(CategoryDtos.SaveRequest request) {
        CurrentUser.UserIdentity user = currentUser.required();
        Long departmentId = effectiveDepartment(user, request.departmentId());
        String componentType = normalizeType(request.componentType());
        CategoryDtos.SaveRequest normalized = normalizeRequest(request, componentType, departmentId);
        Long id = categoryMapper.nextId();
        try {
            categoryMapper.insert(id, normalized, componentType, departmentId, defaultSortNo(request.sortNo()),
                    flag(request.enabled()), flag(request.visible()), user.id());
        } catch (DuplicateKeyException exception) {
            throw new BusinessException("CATEGORY_409", "该类型下的分类编码已经存在");
        }
        return findRequired(id);
    }

    /**
     * description : 使用乐观锁更新组件分类
     *
     * @param id 分类主键
     * @param request 分类保存参数
     * @return 更新后的分类
     */
    @Transactional
    public CategoryDtos.CategoryItem update(Long id, CategoryDtos.SaveRequest request) {
        CurrentUser.UserIdentity user = currentUser.required();
        CategoryDtos.CategoryItem current = findRequired(id);
        assertScope(user, current.departmentId());
        Long departmentId = effectiveDepartment(user, request.departmentId());
        String componentType = normalizeType(request.componentType());
        CategoryDtos.SaveRequest normalized = normalizeRequest(request, componentType, departmentId);
        int version = request.versionLock() == null ? current.versionLock() : request.versionLock();
        int changed;
        try {
            changed = categoryMapper.update(id, normalized, componentType, departmentId,
                    defaultSortNo(request.sortNo()), flag(request.enabled()), flag(request.visible()), user.id(), version);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException("CATEGORY_409", "该类型下的分类编码已经存在");
        }
        if (changed == 0) {
            throw new BusinessException("CATEGORY_409", "分类已被其他人修改，请刷新后重试");
        }
        return findRequired(id);
    }

    /**
     * description : 逻辑删除分类，存在组件时拒绝删除
     *
     * @param id 分类主键
     */
    @Transactional
    public void delete(Long id) {
        CurrentUser.UserIdentity user = currentUser.required();
        CategoryDtos.CategoryItem current = findRequired(id);
        assertScope(user, current.departmentId());
        int components = categoryMapper.countComponents(id);
        if (components > 0) {
            throw new BusinessException("CATEGORY_IN_USE",
                    "该分类下还有 " + components + " 个组件，请先转移或删除组件后再删除分类");
        }
        if (categoryMapper.delete(id, user.id()) == 0) {
            throw new BusinessException("CATEGORY_404", "分类不存在或已被删除");
        }
        auditService.success(user.id(), "CATEGORY_DELETE", "COMPONENT_CATEGORY", id, current.code());
    }

    /**
     * description : 查询分类下的组件，并校验当前用户的数据权限
     *
     * @param id 分类主键
     * @param keyword 组件名称或编码关键字
     * @return 分类下的组件列表
     */
    @Transactional(readOnly = true)
    public List<CategoryDtos.ComponentItem> components(Long id, String keyword) {
        CurrentUser.UserIdentity user = currentUser.required();
        CategoryDtos.CategoryItem category = findRequired(id);
        assertScope(user, category.departmentId());
        return categoryMapper.findComponents(id, normalizeKeyword(keyword));
    }

    /**
     * description : 查询分类，不存在时抛出业务异常
     *
     * @param id 分类主键
     * @return 分类信息
     */
    private CategoryDtos.CategoryItem findRequired(Long id) {
        CategoryDtos.CategoryItem category = categoryMapper.findById(id);
        if (category == null) {
            throw new BusinessException("CATEGORY_404", "分类不存在");
        }
        return category;
    }

    /**
     * description : 根据角色确定实际部门并检查部门是否启用
     *
     * @param user 当前用户
     * @param requested 管理员请求的部门
     * @return 实际部门主键
     */
    private Long effectiveDepartment(CurrentUser.UserIdentity user, Long requested) {
        Long departmentId = user.admin() ? requested : user.departmentId();
        if (departmentId == null || categoryMapper.countEnabledDepartment(departmentId) == 0) {
            throw new BusinessException("DEPARTMENT_404", "所属部门不存在");
        }
        return departmentId;
    }

    /**
     * description : 校验用户是否有权维护目标部门数据
     *
     * @param user 当前用户
     * @param departmentId 目标部门
     */
    private void assertScope(CurrentUser.UserIdentity user, Long departmentId) {
        if (!user.admin() && !Objects.equals(user.departmentId(), departmentId)) {
            throw new BusinessException("AUTH_403", "不能维护其他部门的分类");
        }
    }

    /**
     * description : 标准化并校验组件类型
     *
     * @param type 原始组件类型
     * @return BASE 或 BUSINESS
     */
    private String normalizeType(String type) {
        String normalized = type == null ? "" : type.trim().toUpperCase();
        if (!"BASE".equals(normalized) && !"BUSINESS".equals(normalized)) {
            throw new BusinessException("CATEGORY_TYPE", "组件类型只能是基础组件或业务组件");
        }
        return normalized;
    }

    /**
     * description : 将分类输入转换为去除首尾空格的保存参数
     *
     * @param request 原始参数
     * @param type 组件类型
     * @param departmentId 部门主键
     * @return 标准化参数
     */
    private CategoryDtos.SaveRequest normalizeRequest(CategoryDtos.SaveRequest request, String type, Long departmentId) {
        return new CategoryDtos.SaveRequest(request.name().trim(), request.code().trim(), type, departmentId,
                request.sortNo(), request.enabled(), request.visible(), request.iconName(), request.remark(),
                request.versionLock());
    }

    /**
     * description : 标准化可选关键字
     *
     * @param keyword 原始关键字
     * @return 标准化关键字
     */
    private String normalizeKeyword(String keyword) {
        return keyword == null || keyword.isBlank() ? null : keyword.trim();
    }

    /**
     * description : 将布尔值转换为 Oracle NUMBER 标识
     *
     * @param value 布尔值
     * @return 1 或 0
     */
    private int flag(boolean value) {
        return value ? 1 : 0;
    }

    /**
     * description : 返回默认排序值
     *
     * @param sortNo 可选排序值
     * @return 有效排序值
     */
    private int defaultSortNo(Integer sortNo) {
        return sortNo == null ? 0 : sortNo;
    }
}
