package com.company.componenthub.auth.application;

import com.company.componenthub.auth.dto.UserManagementDtos.*;
import com.company.componenthub.auth.infrastructure.AuthMapper;
import com.company.componenthub.auth.infrastructure.UserManagementMapper;
import com.company.componenthub.auth.infrastructure.UserManagementMapper.UserRecord;
import com.company.componenthub.common.dto.PageResponse;
import com.company.componenthub.common.error.BusinessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.*;

@Service
public class UserManagementService {
    private static final Set<String> ROLES = Set.of("ADMIN", "MAINTAINER", "USER");
    private final UserManagementMapper mapper;
    private final AuthMapper auth;
    private final CurrentUser currentUser;
    private final PasswordEncoder encoder;

    public UserManagementService(UserManagementMapper mapper, AuthMapper auth, CurrentUser currentUser, PasswordEncoder encoder) {
        this.mapper = mapper;
        this.auth = auth;
        this.currentUser = currentUser;
        this.encoder = encoder;
    }

    @Transactional(readOnly=true)
    public PageResponse<UserItem> list(String keyword, String status, String role, Long departmentId, int pageNo, int pageSize) {
        admin();
        if (pageNo < 1 || pageSize < 1 || pageSize > 100 || (departmentId != null && departmentId <= 0)
                || (status != null && !Set.of("ENABLED", "DISABLED", "CANCELLED").contains(status))
                || (role != null && !ROLES.contains(role)) || (keyword != null && keyword.length() > 128)) throw new IllegalArgumentException("无效筛选条件");
        String search = keyword == null || keyword.isBlank() ? null : "%" + keyword.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        long total = mapper.count(search, status, role, departmentId);
        long offset = (long) (pageNo - 1) * pageSize;
        var rows = mapper.list(search, status, role, departmentId, offset, offset + pageSize);
        Map<Long, List<String>> roles = new HashMap<>();
        if (!rows.isEmpty()) mapper.rolesForUsers(rows.stream().map(UserRecord::id).toList())
                .forEach(item -> roles.computeIfAbsent(item.userId(), ignored -> new ArrayList<>()).add(item.code()));
        return new PageResponse<>(rows.stream().map(row -> new UserItem(row.id(), row.employeeNo(), row.name(), row.departmentId(), row.departmentName(),
                row.deleted() == 1 ? "CANCELLED" : row.status(), List.copyOf(roles.getOrDefault(row.id(), List.of())), row.createdAt(), row.updatedAt(), row.versionLock())).toList(), pageNo, pageSize, total);
    }

    @Transactional(readOnly=true)
    public List<RoleOption> roles() { admin(); return mapper.roleOptions(); }

    @Transactional
    public Long create(CreateUser request) {
        Long actor = admin();
        lockAdministration();
        String employeeNo = request.employeeNo().trim().toUpperCase(Locale.ROOT);
        if (mapper.countEmployee(employeeNo) > 0) throw new BusinessException("USER_409", "该工号已被使用，含已注销账号");
        department(request.departmentId());
        List<String> roles = validateRoles(request.roles());
        String hash = password(request.password(), request.confirmPassword());
        Long id = mapper.nextId();
        try { changed(mapper.insert(id, employeeNo, request.name().trim(), request.departmentId(), hash, actor)); }
        catch (org.springframework.dao.DuplicateKeyException exception) { throw new BusinessException("USER_409", "该工号已被使用，含已注销账号"); }
        assignRoles(id, roles, actor);
        return id;
    }

    @Transactional
    public void update(Long id, UpdateUser request) {
        Long actor = admin();
        lock(id, request.versionLock());
        department(request.departmentId());
        changed(mapper.updateProfile(id, request.name().trim(), request.departmentId(), request.versionLock(), actor));
    }

    @Transactional
    public void changeRoles(Long id, ChangeRoles request) {
        Long actor = admin();
        UserRecord row = lock(id, request.versionLock());
        List<String> roles = validateRoles(request.roles());
        if (!roles.contains("ADMIN")) {
            if (id.equals(actor)) throw new BusinessException("USER_SELF", "不能移除当前账号的管理员角色");
            preserveAdministrator(row);
        }
        changed(mapper.touch(id, request.versionLock(), actor));
        mapper.clearRoles(id);
        assignRoles(id, roles, actor);
    }

    @Transactional
    public void changeStatus(Long id, ChangeStatus request) {
        Long actor = admin();
        UserRecord row = lock(id, request.versionLock());
        if (!Set.of("ENABLED", "DISABLED").contains(request.status())) throw new IllegalArgumentException("无效账号状态");
        if (request.status().equals(row.status())) return;
        if ("DISABLED".equals(request.status())) {
            notSelf(id, actor);
            preserveAdministrator(row);
        }
        changed(mapper.updateStatus(id, request.status(), request.versionLock(), actor));
    }

    @Transactional
    public void resetPassword(Long id, ResetPassword request) {
        Long actor = admin();
        lock(id, request.versionLock());
        String hash = password(request.password(), request.confirmPassword());
        changed(mapper.updatePassword(id, hash, request.versionLock(), actor));
    }

    @Transactional
    public void cancel(Long id, CancelUser request) {
        Long actor = admin();
        UserRecord row = lock(id, request.versionLock());
        notSelf(id, actor);
        preserveAdministrator(row);
        // Keep user/role records and business foreign keys for historical attribution.
        changed(mapper.cancel(id, request.versionLock(), actor));
    }

    private Long admin() {
        var actor = currentUser.required();
        if (!actor.admin()) throw new BusinessException("AUTH_403", "仅管理员可管理用户");
        return actor.id();
    }

    private void lockAdministration() {
        if (mapper.lockAdminRole() == null) throw new BusinessException("ROLE_404", "管理员基础角色不存在，请先初始化角色配置");
    }

    private UserRecord lock(Long id, Long version) {
        lockAdministration();
        var row = mapper.lockUser(id).orElseThrow(() -> new BusinessException("USER_404", "用户不存在"));
        if (row.deleted() == 1) throw new BusinessException("USER_CANCELLED", "账号已注销，不能再修改");
        if (version == null || row.versionLock() != version) throw new BusinessException("USER_409", "用户信息已变更，请刷新后重试");
        return row;
    }

    private void department(Long id) {
        if (auth.countDepartment(id) == 0) throw new BusinessException("DEPARTMENT_404", "所属部门不存在或已停用");
    }

    private List<String> validateRoles(List<String> roles) {
        if (roles == null || roles.isEmpty() || roles.size() > 3 || new HashSet<>(roles).size() != roles.size() || !ROLES.containsAll(roles)
                || !mapper.roleOptions().stream().map(RoleOption::code).toList().containsAll(roles)) throw new IllegalArgumentException("请选择有效角色");
        return List.copyOf(roles);
    }

    private String password(String password, String confirmation) {
        if (password == null || password.isBlank() || password.length() < 8 || password.length() > 64
                || password.getBytes(StandardCharsets.UTF_8).length > 72) throw new BusinessException("USER_PASSWORD", "密码需为 8～64 个字符且 UTF-8 不超过 72 字节");
        if (!password.equals(confirmation)) throw new BusinessException("REGISTER_PASSWORD", "两次输入的密码不一致");
        return encoder.encode(password);
    }

    private void assignRoles(Long id, List<String> roles, Long actor) {
        for (String role : roles) if (mapper.insertRole(id, role, actor) != 1) throw new BusinessException("ROLE_409", "角色配置已变更，请刷新后重试");
    }

    private void preserveAdministrator(UserRecord row) {
        if ("ENABLED".equals(row.status()) && auth.findRoles(row.id()).contains("ADMIN") && mapper.countEnabledAdmins() <= 1) {
            throw new BusinessException("USER_LAST_ADMIN", "至少保留一个启用的管理员账号");
        }
    }
    private void notSelf(Long id, Long actor) {
        if (id.equals(actor)) throw new BusinessException("USER_SELF", "不能停用或注销当前登录账号");
    }
    private void changed(int affected) {
        if (affected != 1) throw new BusinessException("USER_409", "用户信息已变更，请刷新后重试");
    }
}
