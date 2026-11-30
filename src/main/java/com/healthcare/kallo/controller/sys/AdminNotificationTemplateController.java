package com.healthcare.kallo.controller.sys;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.sys.CreateNotificationTemplateRequest;
import com.healthcare.kallo.dto.request.sys.NotificationVersionedReasonRequest;
import com.healthcare.kallo.dto.request.sys.UpdateNotificationTemplateRequest;
import com.healthcare.kallo.dto.response.sys.AdminNotificationTemplateResponse;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.sys.AdminNotificationTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/notifications/templates")
@Tag(name = "Admin Notification Templates", description = "Manage reusable notification content templates")
public class AdminNotificationTemplateController {
  private final AdminNotificationTemplateService templates;

  public AdminNotificationTemplateController(AdminNotificationTemplateService templates) {
    this.templates = templates;
  }

  @GetMapping
  @Operation(summary = "List and filter notification templates")
  public ApiResponse<PageResponse<AdminNotificationTemplateResponse>> list(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) Boolean active,
      @RequestParam(defaultValue = "updatedAt,desc") String sort,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.success(templates.list(q, active, sort, page, size));
  }

  @GetMapping("/{id}")
  @Operation(summary = "Get notification template detail")
  public ApiResponse<AdminNotificationTemplateResponse> detail(@PathVariable UUID id) {
    return ApiResponse.success(templates.getDetail(id));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Create a notification template")
  public ApiResponse<AdminNotificationTemplateResponse> create(
      @Valid @RequestBody CreateNotificationTemplateRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        templates.create(CurrentUser.id(authentication), request, httpRequest.getRemoteAddr()));
  }

  @PutMapping("/{id}")
  @Operation(summary = "Update a notification template")
  public ApiResponse<AdminNotificationTemplateResponse> update(
      @PathVariable UUID id,
      @Valid @RequestBody UpdateNotificationTemplateRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        templates.update(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{id}/activate")
  @Operation(summary = "Activate a notification template")
  public ApiResponse<AdminNotificationTemplateResponse> activate(
      @PathVariable UUID id,
      @Valid @RequestBody NotificationVersionedReasonRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        templates.activate(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{id}/deactivate")
  @Operation(summary = "Deactivate a notification template")
  public ApiResponse<AdminNotificationTemplateResponse> deactivate(
      @PathVariable UUID id,
      @Valid @RequestBody NotificationVersionedReasonRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        templates.deactivate(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }
}
