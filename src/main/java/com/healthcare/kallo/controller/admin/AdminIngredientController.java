package com.healthcare.kallo.controller.admin;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.admin.AdminReasonRequest;
import com.healthcare.kallo.dto.request.admin.CreateIngredientRequest;
import com.healthcare.kallo.dto.request.admin.UpdateIngredientRequest;
import com.healthcare.kallo.dto.response.admin.AdminIngredientDetail;
import com.healthcare.kallo.dto.response.admin.AdminIngredientListItem;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.admin.AdminIngredientService;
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
@RequestMapping("/api/admin/ingredients")
@Tag(name = "Admin Ingredients", description = "Admin shared ingredient and allergen management")
public class AdminIngredientController {

  private final AdminIngredientService ingredientService;

  public AdminIngredientController(AdminIngredientService ingredientService) {
    this.ingredientService = ingredientService;
  }

  @GetMapping
  @Operation(summary = "List and filter shared ingredients")
  public ApiResponse<PageResponse<AdminIngredientListItem>> list(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) Boolean allergen,
      @RequestParam(required = false) Boolean active,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.success(ingredientService.listIngredients(q, allergen, active, page, size));
  }

  @GetMapping("/{id}")
  @Operation(summary = "Get shared ingredient details with usage counts")
  public ApiResponse<AdminIngredientDetail> detail(@PathVariable UUID id) {
    return ApiResponse.success(ingredientService.getDetail(id));
  }

  @PostMapping
  @Operation(summary = "Create a shared system ingredient")
  public ResponseEntity<ApiResponse<AdminIngredientDetail>> create(
      @Valid @RequestBody CreateIngredientRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    AdminIngredientDetail created =
        ingredientService.createIngredient(
            CurrentUser.id(authentication), request, httpRequest.getRemoteAddr());
    return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(created));
  }

  @PutMapping("/{id}")
  @Operation(summary = "Update a shared system ingredient")
  public ApiResponse<AdminIngredientDetail> update(
      @PathVariable UUID id,
      @Valid @RequestBody UpdateIngredientRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        ingredientService.updateIngredient(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{id}/deactivate")
  @Operation(summary = "Deactivate a shared ingredient if unused")
  public ApiResponse<AdminIngredientDetail> deactivate(
      @PathVariable UUID id,
      @Valid @RequestBody(required = false) AdminReasonRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        ingredientService.deactivateIngredient(
            CurrentUser.id(authentication),
            id,
            request != null ? request.reason() : null,
            httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{id}/activate")
  @Operation(summary = "Activate a shared ingredient")
  public ApiResponse<AdminIngredientDetail> activate(
      @PathVariable UUID id,
      @Valid @RequestBody(required = false) AdminReasonRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        ingredientService.activateIngredient(
            CurrentUser.id(authentication),
            id,
            request != null ? request.reason() : null,
            httpRequest.getRemoteAddr()));
  }
}
