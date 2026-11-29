package com.healthcare.kallo.controller.admin;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.admin.UpdateUserRoleRequest;
import com.healthcare.kallo.dto.request.admin.UpdateUserStatusRequest;
import com.healthcare.kallo.dto.response.admin.AdminDeviceResponse;
import com.healthcare.kallo.dto.response.admin.AdminSessionResponse;
import com.healthcare.kallo.dto.response.admin.AdminUserDetail;
import com.healthcare.kallo.dto.response.admin.AdminUserListItem;
import com.healthcare.kallo.model.auth.enums.AuthProvider;
import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.admin.AdminUserCommandService;
import com.healthcare.kallo.service.admin.AdminUserQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/users")
@Tag(name = "Admin Users", description = "Admin user management endpoints")
public class AdminUserController {
  private final AdminUserQueryService queryService;
  private final AdminUserCommandService commandService;

  public AdminUserController(
      AdminUserQueryService queryService, AdminUserCommandService commandService) {
    this.queryService = queryService;
    this.commandService = commandService;
  }

  @GetMapping
  @Operation(summary = "List, search, and filter users")
  public ApiResponse<PageResponse<AdminUserListItem>> list(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) UserStatus status,
      @RequestParam(required = false) Role role,
      @RequestParam(required = false) AuthProvider authProvider,
      @RequestParam(required = false) Boolean googleLinked,
      @RequestParam(required = false) Boolean emailVerified,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate createdFrom,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate createdTo,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(defaultValue = "createdAt,desc") String sort) {
    return ApiResponse.success(
        queryService.listUsers(
            q,
            status,
            role,
            authProvider,
            googleLinked,
            emailVerified,
            createdFrom,
            createdTo,
            page,
            size,
            sort));
  }

  @GetMapping("/{id}")
  @Operation(summary = "Get user account details")
  public ApiResponse<AdminUserDetail> getDetail(@PathVariable UUID id) {
    return ApiResponse.success(queryService.getUserDetail(id));
  }

  @GetMapping("/{id}/devices")
  @Operation(summary = "List user registered devices")
  public ApiResponse<List<AdminDeviceResponse>> listDevices(@PathVariable UUID id) {
    return ApiResponse.success(queryService.listUserDevices(id));
  }

  @GetMapping("/{id}/sessions")
  @Operation(summary = "List user active refresh token sessions")
  public ApiResponse<List<AdminSessionResponse>> listSessions(@PathVariable UUID id) {
    return ApiResponse.success(queryService.listUserSessions(id));
  }

  @PatchMapping("/{id}/status")
  @Operation(summary = "Lock or unlock user account")
  public ApiResponse<AdminUserDetail> updateStatus(
      @PathVariable UUID id,
      @Valid @RequestBody UpdateUserStatusRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        commandService.updateStatus(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }

  @DeleteMapping("/{id}/sessions/{familyId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Revoke a single user session")
  public void revokeSession(
      @PathVariable UUID id,
      @PathVariable UUID familyId,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    commandService.revokeSession(
        CurrentUser.id(authentication), id, familyId, httpRequest.getRemoteAddr());
  }

  @PostMapping("/{id}/sessions/revoke-all")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Revoke all active sessions for a user")
  public void revokeAllSessions(
      @PathVariable UUID id, Authentication authentication, HttpServletRequest httpRequest) {
    commandService.revokeAllSessions(
        CurrentUser.id(authentication), id, httpRequest.getRemoteAddr());
  }

  @PostMapping("/{id}/verification-email")
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(summary = "Trigger verification email resend for a user")
  public ApiResponse<Void> resendVerificationEmail(
      @PathVariable UUID id, Authentication authentication, HttpServletRequest httpRequest) {
    commandService.sendVerificationEmail(
        CurrentUser.id(authentication), id, httpRequest.getRemoteAddr());
    return ApiResponse.success(null);
  }

  @PostMapping("/{id}/password-reset")
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(summary = "Trigger password reset email for a user")
  public ApiResponse<Void> sendPasswordReset(
      @PathVariable UUID id, Authentication authentication, HttpServletRequest httpRequest) {
    commandService.sendPasswordReset(
        CurrentUser.id(authentication), id, httpRequest.getRemoteAddr());
    return ApiResponse.success(null);
  }

  @PatchMapping("/{id}/role")
  @Operation(summary = "Assign or revoke admin role")
  public ApiResponse<AdminUserDetail> updateRole(
      @PathVariable UUID id,
      @Valid @RequestBody UpdateUserRoleRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        commandService.updateRole(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }
}
