package com.company.componenthub.system.dto;

import java.util.List;

/**
 * description : 业务系统管理端 DTO 集合
 */
public final class SystemDtos {
    private SystemDtos() {
    }

    /**
     * description : 业务系统下拉项
     *
     * @param id 系统主键
     * @param code 系统编码
     * @param name 系统名称
     * @param departmentId 所属部门主键
     * @param departmentName 所属部门名称
     */
    public record SystemItem(Long id, String code, String name, Long departmentId, String departmentName) {
    }

    /**
     * description : 下拉选项包装，便于前端区分数据范围
     *
     * @param admin 当前用户是否为平台管理员
     * @param items 系统列表
     */
    public record SystemOptions(boolean admin, List<SystemItem> items) {
    }
}
