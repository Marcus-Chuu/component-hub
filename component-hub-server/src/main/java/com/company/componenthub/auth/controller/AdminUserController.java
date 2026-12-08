package com.company.componenthub.auth.controller;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.auth.application.UserManagementService;
import com.company.componenthub.auth.dto.UserManagementDtos.*;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.common.dto.ApiResponse;
import com.company.componenthub.common.dto.PageResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/users")
@PreAuthorize("hasRole('ADMIN')")
public class AdminUserController {
    private final UserManagementService service;
    private final CurrentUser currentUser;
    private final AuditService audit;

    public AdminUserController(UserManagementService service, CurrentUser currentUser, AuditService audit) {
        this.service = service;
        this.currentUser = currentUser;
        this.audit = audit;
    }

    @GetMapping
    public ApiResponse<PageResponse<UserItem>> list(@RequestParam(required=false) String keyword, @RequestParam(required=false) String status,
            @RequestParam(required=false) String role, @RequestParam(required=false) Long departmentId,
            @RequestParam(defaultValue="1") int pageNo, @RequestParam(defaultValue="20") int pageSize) {
        return ApiResponse.success(service.list(keyword, status, role, departmentId, pageNo, pageSize));
    }
    @GetMapping("/roles")
    public ApiResponse<List<RoleOption>> roles() { return ApiResponse.success(service.roles()); }

    @PostMapping
    public ApiResponse<Map<String,Long>> create(@Valid @RequestBody CreateUser request) {
        Long actor = currentUser.required().id();
        try {
            Long id = service.create(request);
            audit.success(actor, "USER_CREATE", "USER", id, "新增用户");
            return ApiResponse.success(Map.of("id", id));
        } catch (RuntimeException exception) {
            audit.failed(actor, "USER_CREATE", "USER", null, "新增用户失败");
            throw exception;
        }
    }
    @PutMapping("/{id}")
    public ApiResponse<Void> update(@PathVariable Long id, @Valid @RequestBody UpdateUser request) {
        return mutate("USER_UPDATE", id, "更新姓名及部门", () -> service.update(id, request));
    }
    @PutMapping("/{id}/roles")
    public ApiResponse<Void> roles(@PathVariable Long id, @Valid @RequestBody ChangeRoles request) {
        return mutate("USER_ROLES", id, "角色调整为 " + String.join(",", request.roles()), () -> service.changeRoles(id, request));
    }
    @PutMapping("/{id}/status")
    public ApiResponse<Void> status(@PathVariable Long id, @Valid @RequestBody ChangeStatus request) {
        return mutate("USER_STATUS", id, "账号状态调整为 " + request.status(), () -> service.changeStatus(id, request));
    }
    @PutMapping("/{id}/password")
    public ApiResponse<Void> password(@PathVariable Long id, @Valid @RequestBody ResetPassword request) {
        return mutate("USER_RESET_PASSWORD", id, "管理员重置密码，旧登录凭证失效", () -> service.resetPassword(id, request));
    }
    @PostMapping("/{id}/cancel")
    public ApiResponse<Void> cancel(@PathVariable Long id, @Valid @RequestBody CancelUser request) {
        return mutate("USER_CANCEL", id, "注销账号，保留历史关联", () -> service.cancel(id, request));
    }
    private ApiResponse<Void> mutate(String action, Long id, String detail, Runnable mutation) {
        Long actor = currentUser.required().id();
        try {
            mutation.run();
            audit.success(actor, action, "USER", id, detail);
            return ApiResponse.success();
        } catch (RuntimeException exception) {
            audit.failed(actor, action, "USER", id, "用户管理操作失败");
            throw exception;
        }
    }
}
