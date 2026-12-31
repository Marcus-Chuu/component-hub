package com.company.componenthub.auth.infrastructure;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;

@Mapper
public interface AuthMapper {

    /**
     * description : 根据员工工号查询登录用户及部门信息
     *
     * @param employeeNo 员工工号
     * @return 用户持久化数据；不存在时返回空
     */
    Optional<UserRow> findUser(@Param("employeeNo") String employeeNo);
    Optional<UserRow> findUserById(@Param("userId") Long userId);
    int changePassword(@Param("userId") Long userId, @Param("version") long version, @Param("hash") String hash);

    /**
     * description : 查询指定用户拥有的全部角色编码
     *
     * @param userId 用户主键
     * @return 角色编码列表
     */
    List<String> findRoles(@Param("userId") Long userId);

    Optional<SessionRow> findSession(@Param("userId") Long userId);

    /**
     * description : 统计指定员工工号是否已经注册
     *
     * @param employeeNo 员工工号
     * @return 匹配的账号数量，包含保留工号的已注销账号
     */
    int countEmployee(@Param("employeeNo") String employeeNo);

    /**
     * description : 检查部门是否存在且处于启用状态
     *
     * @param id 部门主键
     * @return 匹配的有效部门数量
     */
    int countDepartment(@Param("id") Long id);

    /**
     * description : 获取 Oracle 11g 用户序列的下一个主键
     *
     * @return 新用户主键
     */
    Long nextUserId();

    /**
     * description : 新增一个启用状态的系统用户
     *
     * @param id 用户主键
     * @param employeeNo 员工工号
     * @param name 用户姓名
     * @param passwordHash BCrypt 密码摘要
     * @param departmentId 部门主键
     * @return 受影响行数
     */
    int insertUser(@Param("id") Long id, @Param("employeeNo") String employeeNo, @Param("name") String name,
                   @Param("passwordHash") String passwordHash, @Param("departmentId") Long departmentId);

    /**
     * description : 为新注册用户分配默认 USER 角色
     *
     * @param userId 用户主键
     * @return 受影响行数
     */
    int insertDefaultRole(@Param("userId") Long userId);

    /**
     * description : 认证查询使用的用户持久化投影
     *
     * @param id 用户主键
     * @param employeeNo 员工工号
     * @param name 用户姓名
     * @param passwordHash 密码摘要
     * @param deptId 部门主键
     * @param departmentName 部门名称
     * @param status 用户状态
     */
    record UserRow(Long id, String employeeNo, String name, String passwordHash, Long deptId,
                   String departmentName, String status, long versionLock, boolean passwordChangeRequired) {
        @org.apache.ibatis.annotations.AutomapConstructor
        public UserRow { }
        public UserRow(Long id, String employeeNo, String name, String passwordHash, Long deptId,
                       String departmentName, String status, long versionLock) {
            this(id, employeeNo, name, passwordHash, deptId, departmentName, status, versionLock, false);
        }
    }

    record SessionRow(Long id, String status, long versionLock, boolean passwordChangeRequired) {
        @org.apache.ibatis.annotations.AutomapConstructor
        public SessionRow { }
        public SessionRow(Long id, String status, long versionLock) { this(id, status, versionLock, false); }
    }
}
