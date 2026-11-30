package com.healthcare.kallo.controller.admin;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.admin.UpdateBarcodeFailureRequest;
import com.healthcare.kallo.dto.response.admin.AdminBarcodeFailureResponse;
import com.healthcare.kallo.model.food.enums.BarcodeFailureStatus;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.admin.AdminBarcodeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/barcode-failures")
@Tag(name = "Admin Barcode Failures", description = "Admin queue for failed barcode lookups")
public class AdminBarcodeController {

  private final AdminBarcodeService barcodeService;

  public AdminBarcodeController(AdminBarcodeService barcodeService) {
    this.barcodeService = barcodeService;
  }

  @GetMapping
  @Operation(summary = "List failed barcode lookups ordered by miss count")
  public ApiResponse<PageResponse<AdminBarcodeFailureResponse>> list(
      @RequestParam(required = false) BarcodeFailureStatus status,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.success(barcodeService.listFailures(status, page, size));
  }

  @PatchMapping("/{id}")
  @Operation(summary = "Update barcode failure status or link a food item")
  public ApiResponse<AdminBarcodeFailureResponse> update(
      @PathVariable UUID id,
      @Valid @RequestBody UpdateBarcodeFailureRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        barcodeService.updateFailure(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }
}
