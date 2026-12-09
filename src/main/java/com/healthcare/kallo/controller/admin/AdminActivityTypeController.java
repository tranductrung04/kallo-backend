package com.healthcare.kallo.controller.admin;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.admin.AdminReasonRequest;
import com.healthcare.kallo.dto.request.admin.CreateActivityTypeRequest;
import com.healthcare.kallo.dto.request.admin.UpdateActivityTypeRequest;
import com.healthcare.kallo.dto.response.admin.AdminActivityTypeDetail;
import com.healthcare.kallo.dto.response.admin.AdminActivityTypeItem;
import com.healthcare.kallo.model.act.enums.ActivityCategory;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.admin.AdminActivityTypeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/admin/activity-types")
@Tag(name = "Admin Activity Types", description = "Admin activity type and MET catalog management")
public class AdminActivityTypeController {

  private final AdminActivityTypeService activityTypeService;

  public AdminActivityTypeController(AdminActivityTypeService activityTypeService) {
    this.activityTypeService = activityTypeService;
  }

  @GetMapping
  @Operation(summary = "List and filter activity types")
  public ApiResponse<PageResponse<AdminActivityTypeItem>> list(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) ActivityCategory category,
      @RequestParam(required = false) Boolean active,
      @RequestParam(defaultValue = "false") boolean includeUsage,
      @RequestParam(defaultValue = "sortOrder,asc") String sort,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "100") int size) {
    return ApiResponse.success(
        activityTypeService.list(q, category, active, includeUsage, sort, page, size));
  }

  @GetMapping("/{code}")
  @Operation(summary = "Get activity type detail with usage stats, aliases, and core status")
  public ApiResponse<AdminActivityTypeDetail> detail(@PathVariable String code) {
    return ApiResponse.success(activityTypeService.getDetail(code));
  }

  @PostMapping
  @Operation(summary = "Create a new activity type")
  public ResponseEntity<ApiResponse<AdminActivityTypeDetail>> create(
      @Valid @RequestBody CreateActivityTypeRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    AdminActivityTypeDetail created =
        activityTypeService.create(
            CurrentUser.id(authentication), request, httpRequest.getRemoteAddr());
    return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(created));
  }

  @PutMapping("/{code}")
  @Operation(summary = "Update activity type metadata and MET values")
  public ApiResponse<AdminActivityTypeDetail> update(
      @PathVariable String code,
      @Valid @RequestBody UpdateActivityTypeRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        activityTypeService.update(
            CurrentUser.id(authentication), code, request, httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{code}/deactivate")
  @Operation(summary = "Deactivate a non-core activity type")
  public ApiResponse<AdminActivityTypeDetail> deactivate(
      @PathVariable String code,
      @Valid @RequestBody(required = false) AdminReasonRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        activityTypeService.deactivate(
            CurrentUser.id(authentication),
            code,
            request != null ? request.reason() : null,
            httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{code}/activate")
  @Operation(summary = "Activate an activity type")
  public ApiResponse<AdminActivityTypeDetail> activate(
      @PathVariable String code,
      @Valid @RequestBody(required = false) AdminReasonRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        activityTypeService.activate(
            CurrentUser.id(authentication),
            code,
            request != null ? request.reason() : null,
            httpRequest.getRemoteAddr()));
  }

  @PostMapping(value = "/{code}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(summary = "Upload or replace image for an activity type")
  public ApiResponse<AdminActivityTypeDetail> uploadImage(
      @PathVariable String code,
      @RequestPart("file") MultipartFile file,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        activityTypeService.uploadImage(
            CurrentUser.id(authentication), code, file, httpRequest.getRemoteAddr()));
  }

  @DeleteMapping("/{code}/image")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Delete image of an activity type")
  public void deleteImage(
      @PathVariable String code, Authentication authentication, HttpServletRequest httpRequest) {
    activityTypeService.deleteImage(
        CurrentUser.id(authentication), code, httpRequest.getRemoteAddr());
  }
}
