package com.company.componenthub.option.infrastructure;

import com.company.componenthub.option.dto.OptionDtos.SaveOption;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Mapper
public interface OptionMapper {
    List<OptionRow> departments(@Param("keyword") String keyword, @Param("status") String status);
    List<OptionRow> systems(@Param("keyword") String keyword, @Param("status") String status);
    Optional<OptionRow> department(@Param("id") Long id);
    Optional<OptionRow> system(@Param("id") Long id);
    Long lockDepartment(@Param("id") Long id);
    Long lockSystem(@Param("id") Long id);
    int departmentCodeCount(@Param("code") String code);
    int systemCodeCount(@Param("code") String code);
    Long nextDepartmentId();
    Long nextSystemId();
    int insertDepartment(@Param("id") Long id, @Param("option") SaveOption option, @Param("actor") Long actor);
    int insertSystem(@Param("id") Long id, @Param("option") SaveOption option, @Param("actor") Long actor);
    int updateDepartment(@Param("id") Long id, @Param("option") SaveOption option, @Param("version") Long version, @Param("actor") Long actor);
    int updateSystem(@Param("id") Long id, @Param("option") SaveOption option, @Param("version") Long version, @Param("actor") Long actor);
    int deleteDepartment(@Param("id") Long id, @Param("version") Long version, @Param("actor") Long actor);
    int deleteSystem(@Param("id") Long id, @Param("version") Long version, @Param("actor") Long actor);

    record OptionRow(Long id, String code, String name, String status, Long departmentId, String departmentName,
                     int sortNo, long versionLock, long users, long systems, long categories, long components,
                     long repositories, long tasks, long scanLogs, LocalDateTime createdAt, LocalDateTime updatedAt) { }
}
