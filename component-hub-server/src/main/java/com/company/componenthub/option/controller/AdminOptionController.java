package com.company.componenthub.option.controller;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.common.dto.ApiResponse;
import com.company.componenthub.option.application.OptionManagementService;
import com.company.componenthub.option.dto.OptionDtos.*;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/options")
@PreAuthorize("hasRole('ADMIN')")
public class AdminOptionController {
    private final OptionManagementService service;
    private final AuditService audit;
    private final CurrentUser current;

    public AdminOptionController(OptionManagementService service, AuditService audit, CurrentUser current) {
        this.service = service;
        this.audit = audit;
        this.current = current;
    }

    @GetMapping("/{kind}")
    public ApiResponse<List<OptionItem>> list(@PathVariable String kind, @RequestParam(required=false) String keyword, @RequestParam(required=false) String status) {
        return ApiResponse.success(service.list(Kind.parse(kind), keyword, status));
    }

    @PostMapping("/{kind}")
    public ApiResponse<Map<String,Long>> create(@PathVariable String kind, @Valid @RequestBody SaveOption request) {
        Kind type = Kind.parse(kind);
        Long actor = current.required().id();
        try {
            Long id = service.create(type, request);
            audit.success(actor, "OPTION_CREATE", type.name(), id, "新增基础选项 " + request.code());
            return ApiResponse.success(Map.of("id", id));
        } catch (RuntimeException error) {
            audit.failed(actor, "OPTION_CREATE", type.name(), null, "新增基础选项失败");
            throw error;
        }
    }

    @PutMapping("/{kind}/{id}")
    public ApiResponse<Void> update(@PathVariable String kind, @PathVariable Long id, @Valid @RequestBody UpdateOption request) {
        Kind type = Kind.parse(kind);
        return mutate(type, id, "OPTION_UPDATE", () -> service.update(type, id, request));
    }

    @DeleteMapping("/{kind}/{id}")
    public ApiResponse<Void> delete(@PathVariable String kind, @PathVariable Long id, @Valid @RequestBody DeleteOption request) {
        Kind type = Kind.parse(kind);
        return mutate(type, id, "OPTION_DELETE", () -> service.delete(type, id, request));
    }

    private ApiResponse<Void> mutate(Kind kind, Long id, String action, Runnable change) {
        Long actor = current.required().id();
        try {
            change.run();
            audit.success(actor, action, kind.name(), id, "基础选项管理");
            return ApiResponse.success();
        } catch (RuntimeException error) {
            audit.failed(actor, action, kind.name(), id, "基础选项操作失败");
            throw error;
        }
    }
}
