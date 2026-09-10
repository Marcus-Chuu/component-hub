package com.company.componenthub.auth.application;

import com.company.componenthub.common.error.BusinessException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * description : 从 Spring Security 上下文提取当前用户身份和数据权限信息
 */
@Component
public class CurrentUser {
    /**
     * description : 获取必须存在的当前用户
     *
     * @return 用户身份
     */
    public UserIdentity required() {
        Object principal = SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        if (!(principal instanceof Jwt jwt)) {
            throw new BusinessException("AUTH_401", "请先登录");
        }
        List<String> roles = jwt.getClaimAsStringList("roles");
        Number departmentId = jwt.getClaim("departmentId");
        return new UserIdentity(Long.valueOf(jwt.getSubject()), jwt.getClaimAsString("employeeNo"),
                jwt.getClaimAsString("name"), departmentId.longValue(), roles == null ? List.of() : roles);
    }

    /**
     * description : 当前用户身份
     *
     * @param id 用户主键
     * @param employeeNo 工号
     * @param name 姓名
     * @param departmentId 部门主键
     * @param roles 角色
     */
    public record UserIdentity(Long id, String employeeNo, String name, Long departmentId, List<String> roles) {
        /**
         * description : 判断是否管理员
         *
         * @return 判断结果
         */
        public boolean admin() {
            return roles.contains("ADMIN");
        }

        /**
         * description : 判断是否维护者
         *
         * @return 判断结果
         */
        public boolean maintainer() {
            return roles.contains("MAINTAINER");
        }
    }
}
