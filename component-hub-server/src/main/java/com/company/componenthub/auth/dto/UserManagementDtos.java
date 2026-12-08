package com.company.componenthub.auth.dto;

import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
import java.util.List;

public final class UserManagementDtos {
    private UserManagementDtos() { }

    public record UserItem(Long id, String employeeNo, String name, Long departmentId, String departmentName,
                           String status, List<String> roles, LocalDateTime createdAt, LocalDateTime updatedAt, long versionLock) { }
    public record RoleOption(String code, String name) { }
    public record CreateUser(@NotBlank @Size(max=64) String employeeNo, @NotBlank @Size(max=128) String name,
                             @NotNull @Positive Long departmentId, @NotBlank @Size(min=8,max=64) String password,
                             @NotBlank String confirmPassword, @NotEmpty @Size(max=3) List<@NotBlank String> roles) { }
    public record UpdateUser(@NotBlank @Size(max=128) String name, @NotNull @Positive Long departmentId,
                             @NotNull @PositiveOrZero Long versionLock) { }
    public record ChangeRoles(@NotEmpty @Size(max=3) List<@NotBlank String> roles, @NotNull @PositiveOrZero Long versionLock) { }
    public record ChangeStatus(@NotBlank @Pattern(regexp="ENABLED|DISABLED") String status,
                               @NotNull @PositiveOrZero Long versionLock) { }
    public record ResetPassword(@NotBlank @Size(min=8,max=64) String password, @NotBlank String confirmPassword,
                                @NotNull @PositiveOrZero Long versionLock) { }
    public record CancelUser(@NotNull @PositiveOrZero Long versionLock) { }
}
