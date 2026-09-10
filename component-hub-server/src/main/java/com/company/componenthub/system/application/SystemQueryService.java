package com.company.componenthub.system.application;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.system.dto.SystemDtos;
import com.company.componenthub.system.infrastructure.mapper.AdminSystemMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * description : 业务系统查询服务，按登录人的数据范围收口
 */
@Service
public class SystemQueryService {
    /**
     * 系统数据访问
     */
    private final AdminSystemMapper systemMapper;

    /**
     * 当前用户
     */
    private final CurrentUser currentUser;

    /**
     * description : 创建业务系统查询服务
     *
     * @param systemMapper 系统数据访问接口
     * @param currentUser 当前登录用户组件
     */
    public SystemQueryService(AdminSystemMapper systemMapper, CurrentUser currentUser) {
        this.systemMapper = systemMapper;
        this.currentUser = currentUser;
    }

    /**
     * description : 查询当前用户可维护的业务系统
     * 平台管理员拿到全部启用系统，维护者只拿到本部门系统
     *
     * @return 系统下拉选项
     */
    @Transactional(readOnly = true)
    public SystemDtos.SystemOptions options() {
        CurrentUser.UserIdentity user = currentUser.required();
        List<SystemDtos.SystemItem> items = systemMapper.findOptions(user.admin(), user.departmentId());
        return new SystemDtos.SystemOptions(user.admin(), items);
    }
}
