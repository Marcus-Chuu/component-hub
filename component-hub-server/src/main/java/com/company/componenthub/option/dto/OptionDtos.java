package com.company.componenthub.option.dto;

import jakarta.validation.constraints.*;
import jakarta.validation.Valid;
import java.time.LocalDateTime;

public final class OptionDtos {
    private OptionDtos() { }
    public enum Kind {
        DEPARTMENT, SYSTEM;
        public static Kind parse(String kind) {
            return switch (kind) {
                case "departments" -> DEPARTMENT;
                case "systems" -> SYSTEM;
                default -> throw new IllegalArgumentException("不支持的基础选项类型");
            };
        }
    }
    public record References(long users, long systems, long categories, long components, long repositories, long tasks, long scanLogs) {
        public long total() { return users + systems + categories + components + repositories + tasks + scanLogs; }
    }
    public record OptionItem(Long id, String code, String name, String status, Long departmentId, String departmentName,
                             int sortNo, long versionLock, References references, LocalDateTime createdAt, LocalDateTime updatedAt) { }
    public record SaveOption(@NotBlank @Size(max=64) String code, @NotBlank @Size(max=128) String name,
                             @NotBlank @Pattern(regexp="ENABLED|DISABLED") String status,
                             @Positive Long departmentId, Integer sortNo) { }
    public record UpdateOption(@Valid @NotNull SaveOption option, @NotNull @PositiveOrZero Long versionLock) { }
    public record DeleteOption(@NotNull @PositiveOrZero Long versionLock) { }
}
