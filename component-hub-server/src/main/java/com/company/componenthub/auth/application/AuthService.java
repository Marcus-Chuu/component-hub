package com.company.componenthub.auth.application;

import com.company.componenthub.auth.dto.AuthDtos;
import com.company.componenthub.auth.infrastructure.AuthMapper;
import com.company.componenthub.common.error.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * description : 用户登录、注册、JWT 签发和资料查询应用服务
 */
@Service
public class AuthService {
    /**
     * 认证数据访问
     */
    private final AuthMapper mapper;

    /**
     * 密码编码器
     */
    private final PasswordEncoder passwordEncoder;

    /**
     * JWT 编码器
     */
    private final JwtEncoder jwtEncoder;

    /**
     * 令牌有效期
     */
    private final Duration tokenValidity;

    /**
     * description : 创建认证服务
     *
     * @param mapper 认证数据访问接口
     * @param passwordEncoder 密码编码器
     * @param jwtEncoder JWT 编码器
     * @param tokenValidity 令牌有效期
     */
    public AuthService(AuthMapper mapper, PasswordEncoder passwordEncoder, JwtEncoder jwtEncoder,
                       @Value("${component-hub.auth.token-validity:8h}") Duration tokenValidity) {
        this.mapper = mapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.tokenValidity = tokenValidity;
    }

    /**
     * description : 校验账号密码并签发 JWT
     *
     * @param request 登录请求
     * @return 登录响应
     */
    @Transactional(readOnly = true)
    public AuthDtos.LoginResponse login(AuthDtos.LoginRequest request) {
        AuthMapper.UserRow user = mapper.findUser(request.employeeNo().trim())
                .orElseThrow(() -> new BusinessException("AUTH_401", "工号或密码错误"));
        if (!"ENABLED".equals(user.status()) || !passwordEncoder.matches(request.password(), user.passwordHash())) {
            throw new BusinessException("AUTH_401", "工号或密码错误");
        }
        List<String> roles = mapper.findRoles(user.id());
        AuthDtos.UserProfile profile = profile(user, roles);
        Instant now = Instant.now();
        Instant expiresAt = now.plus(tokenValidity);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("component-hub")
                .issuedAt(now)
                .expiresAt(expiresAt)
                .subject(user.id().toString())
                .claim("employeeNo", user.employeeNo())
                .claim("name", user.name())
                .claim("departmentId", user.deptId())
                .claim("departmentName", user.departmentName())
                .claim("roles", roles)
                .claim("userVersion", user.versionLock())
                .build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return new AuthDtos.LoginResponse(token, tokenValidity.toSeconds(), profile);
    }

    /**
     * description : 注册普通用户并显式保存用户和角色关系主键
     *
     * @param request 注册请求
     */
    @Transactional
    public void register(AuthDtos.RegisterRequest request) {
        if (!request.password().equals(request.confirmPassword())) {
            throw new BusinessException("REGISTER_PASSWORD", "两次输入的密码不一致");
        }
        String employeeNo = request.employeeNo().trim().toUpperCase(java.util.Locale.ROOT);
        if (mapper.countEmployee(employeeNo) > 0) {
            throw new BusinessException("REGISTER_409", "该工号已经注册");
        }
        if (mapper.countDepartment(request.departmentId()) == 0) {
            throw new BusinessException("DEPARTMENT_404", "所属部门不存在或已停用");
        }
        Long userId = mapper.nextUserId();
        try {
            mapper.insertUser(userId, employeeNo, request.name().trim(), passwordEncoder.encode(request.password()), request.departmentId());
        } catch (org.springframework.dao.DuplicateKeyException exception) {
            throw new BusinessException("REGISTER_409", "该工号已经注册");
        }
        mapper.insertDefaultRole(userId);
    }

    /**
     * description : 按工号查询用户资料
     *
     * @param employeeNo 工号
     * @return 用户资料
     */
    @Transactional(readOnly = true)
    public AuthDtos.UserProfile profile(String employeeNo) {
        AuthMapper.UserRow user = mapper.findUser(employeeNo)
                .orElseThrow(() -> new BusinessException("AUTH_401", "登录用户不存在"));
        if (!"ENABLED".equals(user.status())) throw new BusinessException("AUTH_401", "账号已停用，请重新登录");
        return profile(user, mapper.findRoles(user.id()));
    }

    /**
     * description : 组装用户资料
     *
     * @param user 用户持久化投影
     * @param roles 角色
     * @return 用户资料
     */
    private AuthDtos.UserProfile profile(AuthMapper.UserRow user, List<String> roles) {
        return new AuthDtos.UserProfile(user.id(), user.employeeNo(), user.name(), user.deptId(), user.departmentName(), roles, user.passwordChangeRequired());
    }

    @Transactional
    public void changePassword(Long id, AuthDtos.ChangePasswordRequest request) {
        var user = mapper.findUserById(id).orElseThrow(() -> new BusinessException("AUTH_401", "登录账号不存在"));
        if (!"ENABLED".equals(user.status()) || !passwordEncoder.matches(request.currentPassword(), user.passwordHash()))
            throw new BusinessException("PASSWORD_CURRENT", "当前密码不正确");
        if (!request.password().equals(request.confirmPassword())) throw new BusinessException("REGISTER_PASSWORD", "两次输入的密码不一致");
        if (request.password().isBlank() || request.password().length() < 8 || request.password().length() > 64
                || request.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
            throw new BusinessException("USER_PASSWORD", "密码需为 8～64 个字符且 UTF-8 不超过 72 字节");
        if (passwordEncoder.matches(request.password(), user.passwordHash()))
            throw new BusinessException("USER_PASSWORD", "新密码不能与当前密码相同");
        if (mapper.changePassword(id, user.versionLock(), passwordEncoder.encode(request.password())) != 1)
            throw new BusinessException("USER_409", "账号已变更，请重新登录后修改密码");
    }
}
