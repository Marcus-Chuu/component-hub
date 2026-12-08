package com.company.componenthub.option.application;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.option.dto.OptionDtos.*;
import com.company.componenthub.option.infrastructure.OptionMapper;
import com.company.componenthub.option.infrastructure.OptionMapper.OptionRow;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class OptionManagementService {
    private final OptionMapper mapper;
    private final CurrentUser current;

    public OptionManagementService(OptionMapper mapper, CurrentUser current) {
        this.mapper = mapper;
        this.current = current;
    }

    @Transactional(readOnly=true)
    public List<OptionItem> list(Kind kind, String keyword, String status) {
        admin();
        if ((keyword != null && keyword.length() > 128)
                || (status != null && !Set.of("ENABLED", "DISABLED").contains(status))) {
            throw new IllegalArgumentException("无效筛选条件");
        }
        String query = keyword == null || keyword.isBlank() ? null
                : "%" + keyword.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        List<OptionRow> rows = kind == Kind.DEPARTMENT
                ? mapper.departments(query, status) : mapper.systems(query, status);
        return rows.stream().map(this::item).toList();
    }

    @Transactional
    public Long create(Kind kind, SaveOption request) {
        Long actor = admin();
        SaveOption option = normalize(kind, request);
        if (codeCount(kind, option.code()) > 0) {
            throw duplicate();
        }
        if (kind == Kind.SYSTEM) {
            enabledDepartment(option.departmentId());
        }
        Long id = kind == Kind.DEPARTMENT ? mapper.nextDepartmentId() : mapper.nextSystemId();
        try {
            changed(kind == Kind.DEPARTMENT
                    ? mapper.insertDepartment(id, option, actor) : mapper.insertSystem(id, option, actor));
        } catch (DuplicateKeyException exception) {
            throw duplicate();
        }
        return id;
    }

    @Transactional
    public void update(Kind kind, Long id, UpdateOption request) {
        Long actor = admin();
        SaveOption option = normalize(kind, request.option());
        // Lock the owning department before the system. Existing disabled parents may be retained.
        if (kind == Kind.SYSTEM) {
            var existing = mapper.system(id)
                    .orElseThrow(() -> new BusinessException("OPTION_404", "系统不存在"));
            boolean moving = !Objects.equals(existing.departmentId(), option.departmentId());
            boolean enabling = !"ENABLED".equals(existing.status()) && "ENABLED".equals(option.status());
            if (moving || enabling) {
                enabledDepartment(option.departmentId());
            } else if (option.departmentId() == null || mapper.lockDepartment(option.departmentId()) == null) {
                throw new BusinessException("DEPARTMENT_404", "所属部门不存在");
            }
        }
        OptionRow row = lock(kind, id, request.versionLock());
        if (!row.code().equalsIgnoreCase(option.code()) && codeCount(kind, option.code()) > 0) {
            throw duplicate();
        }
        if (kind == Kind.SYSTEM && !Objects.equals(row.departmentId(), option.departmentId())
                && references(row).total() > 0) {
            throw new BusinessException("OPTION_409", "系统已有关联数据，不能变更所属部门；请新建系统或先迁移关联数据");
        }
        try {
            changed(kind == Kind.DEPARTMENT
                    ? mapper.updateDepartment(id, option, request.versionLock(), actor)
                    : mapper.updateSystem(id, option, request.versionLock(), actor));
        } catch (DuplicateKeyException exception) {
            throw duplicate();
        }
    }

    @Transactional
    public void delete(Kind kind, Long id, DeleteOption request) {
        Long actor = admin();
        OptionRow row = lock(kind, id, request.versionLock());
        if (references(row).total() > 0) {
            throw new BusinessException("OPTION_REFERENCED", "选项已被引用（含历史数据），不能删除，请停用或先迁移关联数据");
        }
        changed(kind == Kind.DEPARTMENT
                ? mapper.deleteDepartment(id, request.versionLock(), actor)
                : mapper.deleteSystem(id, request.versionLock(), actor));
    }

    private OptionRow lock(Kind kind, Long id, Long version) {
        Long locked = kind == Kind.DEPARTMENT ? mapper.lockDepartment(id) : mapper.lockSystem(id);
        if (locked == null) {
            throw new BusinessException("OPTION_404", "选项不存在或已删除");
        }
        var row = (kind == Kind.DEPARTMENT ? mapper.department(id) : mapper.system(id))
                .orElseThrow(() -> new BusinessException("OPTION_404", "选项不存在"));
        if (version == null || version != row.versionLock()) {
            throw new BusinessException("OPTION_409", "选项已变更，请刷新后重试");
        }
        return row;
    }

    private void enabledDepartment(Long id) {
        if (id == null || mapper.lockDepartment(id) == null) {
            throw new BusinessException("DEPARTMENT_404", "所属部门不存在");
        }
        var department = mapper.department(id)
                .orElseThrow(() -> new BusinessException("DEPARTMENT_404", "所属部门不存在"));
        if (!"ENABLED".equals(department.status())) {
            throw new BusinessException("OPTION_DEPARTMENT", "所属部门已停用，请先启用部门");
        }
    }

    private SaveOption normalize(Kind kind, SaveOption request) {
        String code = request.code().trim().toUpperCase(Locale.ROOT);
        String name = request.name().trim();
        if (code.isBlank() || code.length() > 64 || name.isBlank()
                || !Set.of("ENABLED", "DISABLED").contains(request.status())) {
            throw new IllegalArgumentException("选项配置不正确");
        }
        return new SaveOption(code, name, request.status(), kind == Kind.SYSTEM ? request.departmentId() : null,
                kind == Kind.SYSTEM && request.sortNo() != null ? request.sortNo() : 0);
    }

    private int codeCount(Kind kind, String code) {
        return kind == Kind.DEPARTMENT ? mapper.departmentCodeCount(code) : mapper.systemCodeCount(code);
    }

    private References references(OptionRow row) {
        return new References(row.users(), row.systems(), row.categories(), row.components(),
                row.repositories(), row.tasks(), row.scanLogs());
    }

    private OptionItem item(OptionRow row) {
        return new OptionItem(row.id(), row.code(), row.name(), row.status(), row.departmentId(),
                row.departmentName(), row.sortNo(), row.versionLock(), references(row), row.createdAt(), row.updatedAt());
    }

    private Long admin() {
        var actor = current.required();
        if (!actor.admin()) {
            throw new BusinessException("AUTH_403", "仅管理员可配置基础选项");
        }
        return actor.id();
    }

    private void changed(int count) {
        if (count != 1) {
            throw new BusinessException("OPTION_409", "选项已变更或新增了引用，请刷新后重试");
        }
    }

    private BusinessException duplicate() {
        return new BusinessException("OPTION_CODE_409", "编码已被使用（含已删除选项），请使用其他编码");
    }
}
