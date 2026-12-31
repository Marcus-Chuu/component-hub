package com.company.componenthub.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * description : 认证功能请求与响应 DTO 集合
 */
public final class AuthDtos {
    private AuthDtos() {
    }

    /**
     * description : 登录请求
     *
     * @param employeeNo 工号
     * @param password 密码
     */
    public record LoginRequest(@NotBlank String employeeNo, @NotBlank String password) {
    }
    public record ChangePasswordRequest(@NotBlank String currentPassword,
                                         @NotBlank @Size(min=8, max=64) String password,
                                         @NotBlank String confirmPassword) { }

    /**
     * description : 注册请求
     *
     * @param employeeNo 工号
     * @param name 姓名
     * @param departmentId 部门主键
     * @param password 密码
     * @param confirmPassword 确认密码
     */
    public record RegisterRequest(
            @NotBlank @Size(max = 64) String employeeNo,
            @NotBlank @Size(max = 128) String name,
            @NotNull Long departmentId,
            @NotBlank @Size(min = 8, max = 64) String password,
            @NotBlank String confirmPassword) {
    }

    /**
     * description : 用户资料
     *
     * @param id 用户主键
     * @param employeeNo 工号
     * @param name 姓名
     * @param departmentId 部门主键
     * @param departmentName 部门名称
     * @param roles 角色
     */
    public record UserProfile(Long id, String employeeNo, String name, Long departmentId,
                              String departmentName, List<String> roles, boolean passwordChangeRequired) {
    }

    /**
     * description : 登录响应
     *
     * @param accessToken 访问令牌
     * @param expiresIn 有效期秒数
     * @param profile 用户资料
     */
    public record LoginResponse(String accessToken, long expiresIn, UserProfile profile) {
    }
}
