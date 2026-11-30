package com.healthcare.kallo.controller.admin;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.admin.ApproveFoodSubmissionRequest;
import com.healthcare.kallo.dto.request.admin.RejectFoodSubmissionRequest;
import com.healthcare.kallo.dto.response.admin.AdminFoodDetail;
import com.healthcare.kallo.dto.response.admin.AdminFoodSubmissionDetail;
import com.healthcare.kallo.dto.response.admin.AdminFoodSubmissionListItem;
import com.healthcare.kallo.model.food.enums.FoodSubmissionStatus;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.food.FoodSubmissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/food-submissions")
@Tag(name = "Admin Food Submissions", description = "Admin review queue for user food submissions")
public class AdminFoodSubmissionController {

  private final FoodSubmissionService submissionService;

  public AdminFoodSubmissionController(FoodSubmissionService submissionService) {
    this.submissionService = submissionService;
  }

  @GetMapping
  @Operation(summary = "List food submissions by status")
  public ApiResponse<PageResponse<AdminFoodSubmissionListItem>> list(
      @RequestParam(defaultValue = "PENDING") FoodSubmissionStatus status,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.success(submissionService.listAdminSubmissions(status, page, size));
  }

  @GetMapping("/{id}")
  @Operation(summary = "Get food submission detail with similar shared foods")
  public ApiResponse<AdminFoodSubmissionDetail> detail(@PathVariable UUID id) {
    return ApiResponse.success(submissionService.getAdminSubmissionDetail(id));
  }

  @PostMapping("/{id}/approve")
  @Operation(summary = "Approve submission and publish a new verified SYSTEM food")
  public ApiResponse<AdminFoodDetail> approve(
      @PathVariable UUID id,
      @Valid @RequestBody ApproveFoodSubmissionRequest request,
      @RequestParam(defaultValue = "false") boolean allowDuplicateName,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        submissionService.approveSubmission(
            CurrentUser.id(authentication),
            id,
            request,
            allowDuplicateName,
            httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{id}/reject")
  @Operation(summary = "Reject food submission with reason")
  public ApiResponse<AdminFoodSubmissionDetail> reject(
      @PathVariable UUID id,
      @Valid @RequestBody RejectFoodSubmissionRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        submissionService.rejectSubmission(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }
}
