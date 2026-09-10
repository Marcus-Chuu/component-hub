package com.company.componenthub.system.infrastructure.mapper;

import com.company.componenthub.system.dto.SystemDtos;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * description : 管理端业务系统查询数据访问接口
 */
@Mapper
public interface AdminSystemMapper {
    /**
     * description : 按用户数据范围查询启用中的业务系统
     *
     * @param admin 是否平台管理员
     * @param departmentId 维护者所属部门
     * @return 系统列表
     */
    List<SystemDtos.SystemItem> findOptions(@Param("admin") boolean admin,
                                            @Param("departmentId") Long departmentId);
}
