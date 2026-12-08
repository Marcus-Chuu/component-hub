package com.company.componenthub.auth.infrastructure;

import com.company.componenthub.auth.dto.UserManagementDtos.RoleOption;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Mapper
public interface UserManagementMapper {
    long count(@Param("keyword") String keyword, @Param("status") String status, @Param("role") String role, @Param("departmentId") Long departmentId);
    List<UserRecord> list(@Param("keyword") String keyword, @Param("status") String status, @Param("role") String role,
                          @Param("departmentId") Long departmentId, @Param("offset") long offset, @Param("end") long end);
    List<UserRole> rolesForUsers(@Param("ids") List<Long> ids);
    List<RoleOption> roleOptions();
    // Serialize administrator mutations before locking an individual user, protecting the last administrator.
    Long lockAdminRole();
    Optional<UserRecord> lockUser(@Param("id") Long id);
    long countEnabledAdmins();
    int countEmployee(@Param("employeeNo") String employeeNo);
    Long nextId();
    int insert(@Param("id") Long id, @Param("employeeNo") String employeeNo, @Param("name") String name,
               @Param("departmentId") Long departmentId, @Param("passwordHash") String passwordHash, @Param("actor") Long actor);
    int updateProfile(@Param("id") Long id, @Param("name") String name, @Param("departmentId") Long departmentId,
                      @Param("version") Long version, @Param("actor") Long actor);
    int updateStatus(@Param("id") Long id, @Param("status") String status, @Param("version") Long version, @Param("actor") Long actor);
    int updatePassword(@Param("id") Long id, @Param("passwordHash") String passwordHash, @Param("version") Long version, @Param("actor") Long actor);
    int cancel(@Param("id") Long id, @Param("version") Long version, @Param("actor") Long actor);
    int touch(@Param("id") Long id, @Param("version") Long version, @Param("actor") Long actor);
    void clearRoles(@Param("id") Long id);
    int insertRole(@Param("id") Long id, @Param("code") String code, @Param("actor") Long actor);

    record UserRecord(Long id, String employeeNo, String name, Long departmentId, String departmentName, String status,
                      LocalDateTime createdAt, LocalDateTime updatedAt, long versionLock, int deleted) { }
    record UserRole(Long userId, String code) { }
}
