package com.healthcare.kallo.controller.admin;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.response.admin.AdminAuditLogResponse;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.service.admin.AdminAuditService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/audit-logs")
@Tag(name = "Admin Audit Logs", description = "Immutable admin audit log queries")
public class AdminAuditLogController {
  private final AdminAuditService auditService;

  public AdminAuditLogController(AdminAuditService auditService) {
    this.auditService = auditService;
  }

  @GetMapping
  @Operation(summary = "List and filter admin audit logs")
  public ApiResponse<PageResponse<AdminAuditLogResponse>> list(
      @RequestParam(required = false) UUID targetId,
      @RequestParam(required = false) String targetKey,
      @RequestParam(required = false) UUID actorId,
      @RequestParam(required = false) AdminAction action,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.success(
        auditService.list(targetId, targetKey, actorId, action, from, to, page, size));
  }
}
