package com.company.componenthub.auth.controller;

import com.company.componenthub.auth.dto.AuthDtos;
import com.company.componenthub.auth.application.AuthService;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.common.dto.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * description : 用户认证与资料 HTTP 接口
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {
    /**
     * 认证服务
     */
    private final AuthService service;

    /**
     * 审计服务
     */
    private final AuditService auditService;

    /**
     * description : 创建控制器
     *
     * @param service 认证服务
     * @param auditService 审计服务
     */
    public AuthController(AuthService service, AuditService auditService) {
        this.service = service;
        this.auditService = auditService;
    }

    /**
     * description : 用户登录并签发 JWT
     *
     * @param request 登录参数
     * @return 登录结果
     */
    @PostMapping("/login")
    public ApiResponse<AuthDtos.LoginResponse> login(@Valid @RequestBody AuthDtos.LoginRequest request) {
        try {
            AuthDtos.LoginResponse response = service.login(request);
            auditService.success(response.profile().id(), "LOGIN", "USER", response.profile().id(), "工号 " + response.profile().employeeNo());
            return ApiResponse.success(response);
        } catch (RuntimeException exception) {
            auditService.failed(null, "LOGIN", "USER", null, "工号 " + request.employeeNo() + " 登录失败");
            throw exception;
        }
    }

    /**
     * description : 注册普通用户
     *
     * @param request 注册参数
     * @return 成功响应
     */
    @PostMapping("/register")
    public ApiResponse<Void> register(@Valid @RequestBody AuthDtos.RegisterRequest request) {
        service.register(request);
        return ApiResponse.success();
    }

    /**
     * description : 查询当前用户资料
     *
     * @param jwt 当前 JWT
     * @return 用户资料
     */
    @GetMapping("/profile")
    public ApiResponse<AuthDtos.UserProfile> profile(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.success(service.profile(jwt.getClaimAsString("employeeNo")));
    }

    @PostMapping("/password")
    public ApiResponse<Void> password(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AuthDtos.ChangePasswordRequest request) {
        Long id = Long.valueOf(jwt.getSubject());
        service.changePassword(id, request);
        auditService.success(id, "CHANGE_PASSWORD", "USER", id, "用户修改本人密码");
        return ApiResponse.success();
    }
}
