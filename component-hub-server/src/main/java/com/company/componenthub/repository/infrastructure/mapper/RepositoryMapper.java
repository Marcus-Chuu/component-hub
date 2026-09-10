package com.company.componenthub.repository.infrastructure.mapper;

import com.company.componenthub.repository.dto.RepositoryDtos;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * description : 系统仓库配置的数据访问接口
 */
@Mapper
public interface RepositoryMapper {

    /**
     * description : 按部门权限查询仓库配置
     *
     * @param admin 是否管理员
     * @param departmentId 用户部门
     * @return 仓库列表
     */
    List<RepositoryDtos.RepositoryItem> findAll(@Param("admin") boolean admin,
                                                @Param("departmentId") Long departmentId);

    /**
     * description : 查询全部启用仓库，供自动草稿任务使用
     *
     * @return 启用仓库列表
     */
    List<RepositoryDtos.RepositoryItem> findEnabled();

    /**
     * description : 按系统查询仓库配置
     *
     * @param systemId 系统主键
     * @return 仓库配置
     */
    RepositoryDtos.RepositoryItem findBySystemId(@Param("systemId") Long systemId);

    /**
     * description : 按主键查询仓库配置
     *
     * @param id 仓库主键
     * @return 仓库配置
     */
    RepositoryDtos.RepositoryItem findById(@Param("id") Long id);

    /**
     * description : 获取 Oracle 11g 仓库序列值
     *
     * @return 仓库主键
     */
    Long nextId();

    /**
     * description : 新增系统仓库配置
     *
     * @param id 仓库主键
     * @param request 保存参数
     * @param repoUrl 标准化仓库地址
     * @param defaultBranch 标准化默认分支
     * @param enabled 启用标识
     * @param userId 操作用户
     * @return 受影响行数
     */
    int insert(@Param("id") Long id,
               @Param("request") RepositoryDtos.SaveRequest request,
               @Param("repoUrl") String repoUrl,
               @Param("defaultBranch") String defaultBranch,
               @Param("enabled") int enabled,
               @Param("userId") Long userId);

    /**
     * description : 使用乐观锁更新仓库配置
     *
     * @param id 仓库主键
     * @param request 保存参数
     * @param repoUrl 标准化仓库地址
     * @param defaultBranch 标准化默认分支
     * @param enabled 启用标识
     * @param userId 操作用户
     * @param versionLock 乐观锁版本
     * @return 受影响行数
     */
    int update(@Param("id") Long id,
               @Param("request") RepositoryDtos.SaveRequest request,
               @Param("repoUrl") String repoUrl,
               @Param("defaultBranch") String defaultBranch,
               @Param("enabled") int enabled,
               @Param("userId") Long userId,
               @Param("versionLock") int versionLock);

    /**
     * description : 查询启用系统所属部门
     *
     * @param systemId 系统主键
     * @return 部门主键
     */
    Long findSystemDepartment(@Param("systemId") Long systemId);

    /**
     * description : 查询仓库认证凭据（仅服务端使用）
     *
     * @param systemId 系统主键
     * @return 凭据
     */
    RepositoryDtos.Credentials findCredentials(@Param("systemId") Long systemId);
}
