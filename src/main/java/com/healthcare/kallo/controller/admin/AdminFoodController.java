package com.healthcare.kallo.controller.admin;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.admin.AdminFoodRequest;
import com.healthcare.kallo.dto.request.admin.AdminReasonRequest;
import com.healthcare.kallo.dto.request.admin.UpdateFoodIngredientsRequest;
import com.healthcare.kallo.dto.response.admin.AdminFoodDetail;
import com.healthcare.kallo.dto.response.admin.AdminFoodListItem;
import com.healthcare.kallo.model.food.enums.FoodCategory;
import com.healthcare.kallo.model.food.enums.FoodSource;
import com.healthcare.kallo.model.food.enums.FoodVisibility;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.admin.AdminFoodService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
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
@RequestMapping("/api/admin/foods")
@Tag(name = "Admin Foods", description = "Admin shared food, recipe, and image management")
public class AdminFoodController {

  private final AdminFoodService foodService;

  public AdminFoodController(AdminFoodService foodService) {
    this.foodService = foodService;
  }

  @GetMapping
  @Operation(summary = "List and filter shared foods")
  public ApiResponse<PageResponse<AdminFoodListItem>> list(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) FoodCategory category,
      @RequestParam(required = false) FoodSource source,
      @RequestParam(defaultValue = "ACTIVE") FoodVisibility visibility,
      @RequestParam(required = false) Boolean verified,
      @RequestParam(required = false) Boolean hasImage,
      @RequestParam(required = false) Boolean hasPrice,
      @RequestParam(required = false) Boolean hasIngredients,
      @RequestParam(required = false) Boolean allergenReviewed,
      @RequestParam(required = false) Boolean mapped,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(defaultValue = "name,asc") String sort) {
    return ApiResponse.success(
        foodService.listFoods(
            q,
            category,
            source,
            visibility,
            verified,
            hasImage,
            hasPrice,
            hasIngredients,
            allergenReviewed,
            mapped,
            page,
            size,
            sort));
  }

  @GetMapping("/{id}")
  @Operation(summary = "Get shared food details including recipe and usage counts")
  public ApiResponse<AdminFoodDetail> detail(@PathVariable UUID id) {
    return ApiResponse.success(foodService.getDetail(id));
  }

  @PostMapping
  @Operation(summary = "Create a verified system food")
  public ResponseEntity<ApiResponse<AdminFoodDetail>> create(
      @Valid @RequestBody AdminFoodRequest request,
      @RequestParam(defaultValue = "false") boolean allowDuplicateName,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    AdminFoodDetail created =
        foodService.createFood(
            CurrentUser.id(authentication),
            request,
            allowDuplicateName,
            httpRequest.getRemoteAddr());
    return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(created));
  }

  @PutMapping("/{id}")
  @Operation(summary = "Update a shared food with optimistic locking")
  public ApiResponse<AdminFoodDetail> update(
      @PathVariable UUID id,
      @Valid @RequestBody AdminFoodRequest request,
      @RequestParam(defaultValue = "false") boolean allowDuplicateName,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        foodService.updateFood(
            CurrentUser.id(authentication),
            id,
            request,
            allowDuplicateName,
            httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{id}/hide")
  @Operation(summary = "Soft-hide a shared food and unassign AI class mapping if any")
  public ApiResponse<AdminFoodDetail> hide(
      @PathVariable UUID id,
      @Valid @RequestBody AdminReasonRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        foodService.hideFood(
            CurrentUser.id(authentication), id, request.reason(), httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{id}/restore")
  @Operation(summary = "Restore a previously hidden shared food")
  public ApiResponse<AdminFoodDetail> restore(
      @PathVariable UUID id, Authentication authentication, HttpServletRequest httpRequest) {
    return ApiResponse.success(
        foodService.restoreFood(
            CurrentUser.id(authentication), id, httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{id}/verify")
  @Operation(summary = "Mark a shared food (e.g. from Open Food Facts) as verified")
  public ApiResponse<AdminFoodDetail> verify(
      @PathVariable UUID id, Authentication authentication, HttpServletRequest httpRequest) {
    return ApiResponse.success(
        foodService.verifyFood(CurrentUser.id(authentication), id, httpRequest.getRemoteAddr()));
  }

  @PostMapping(value = "/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(summary = "Upload or replace image for a shared food")
  public ApiResponse<AdminFoodDetail> uploadImage(
      @PathVariable UUID id,
      @RequestPart("file") MultipartFile file,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        foodService.uploadFoodImage(
            CurrentUser.id(authentication), id, file, httpRequest.getRemoteAddr()));
  }

  @DeleteMapping("/{id}/image")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Delete image of a shared food")
  public void deleteImage(
      @PathVariable UUID id, Authentication authentication, HttpServletRequest httpRequest) {
    foodService.deleteFoodImage(CurrentUser.id(authentication), id, httpRequest.getRemoteAddr());
  }

  @PutMapping("/{id}/ingredients")
  @Operation(summary = "Replace recipe ingredients, nutrition mode, and allergen review status")
  public ApiResponse<AdminFoodDetail> updateIngredients(
      @PathVariable UUID id,
      @Valid @RequestBody UpdateFoodIngredientsRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        foodService.updateFoodIngredients(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }
}
