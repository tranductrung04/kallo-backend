package com.healthcare.kallo.controller.admin;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.admin.AdminReasonRequest;
import com.healthcare.kallo.dto.request.admin.CreateChronicConditionRequest;
import com.healthcare.kallo.dto.request.admin.UpdateChronicConditionRequest;
import com.healthcare.kallo.dto.response.admin.AdminChronicConditionDetail;
import com.healthcare.kallo.dto.response.admin.AdminChronicConditionItem;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.admin.AdminChronicConditionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/chronic-conditions")
@Tag(name = "Admin Chronic Conditions", description = "Admin chronic condition catalog management")
public class AdminChronicConditionController {

  private final AdminChronicConditionService conditionService;

  public AdminChronicConditionController(AdminChronicConditionService conditionService) {
    this.conditionService = conditionService;
  }

  @GetMapping
  @Operation(summary = "List and filter chronic conditions")
  public ApiResponse<PageResponse<AdminChronicConditionItem>> list(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) Boolean active,
      @RequestParam(defaultValue = "false") boolean includeUsage,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "100") int size) {
    return ApiResponse.success(conditionService.list(q, active, includeUsage, page, size));
  }

  @GetMapping("/{id}")
  @Operation(summary = "Get chronic condition detail with user count and menu rule status")
  public ApiResponse<AdminChronicConditionDetail> detail(@PathVariable UUID id) {
    return ApiResponse.success(conditionService.getDetail(id));
  }

  @PostMapping
  @Operation(summary = "Create a new chronic condition")
  public ResponseEntity<ApiResponse<AdminChronicConditionDetail>> create(
      @Valid @RequestBody CreateChronicConditionRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    AdminChronicConditionDetail created =
        conditionService.create(
            CurrentUser.id(authentication), request, httpRequest.getRemoteAddr());
    return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(created));
  }

  @PutMapping("/{id}")
  @Operation(summary = "Update a chronic condition with optimistic locking")
  public ApiResponse<AdminChronicConditionDetail> update(
      @PathVariable UUID id,
      @Valid @RequestBody UpdateChronicConditionRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        conditionService.update(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{id}/deactivate")
  @Operation(summary = "Deactivate a chronic condition (keeps existing users' menu rules intact)")
  public ApiResponse<AdminChronicConditionDetail> deactivate(
      @PathVariable UUID id,
      @Valid @RequestBody(required = false) AdminReasonRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        conditionService.deactivate(
            CurrentUser.id(authentication),
            id,
            request != null ? request.reason() : null,
            httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{id}/activate")
  @Operation(summary = "Activate a chronic condition")
  public ApiResponse<AdminChronicConditionDetail> activate(
      @PathVariable UUID id,
      @Valid @RequestBody(required = false) AdminReasonRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        conditionService.activate(
            CurrentUser.id(authentication),
            id,
            request != null ? request.reason() : null,
            httpRequest.getRemoteAddr()));
  }
}
