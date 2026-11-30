package com.healthcare.kallo.controller.food;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.dto.request.food.CreateFoodSubmissionRequest;
import com.healthcare.kallo.dto.response.food.FoodSubmissionResponse;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.food.FoodSubmissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/food-submissions")
@Tag(name = "Food Submissions", description = "Submit user custom foods for public catalog review")
public class FoodSubmissionController {

  private final FoodSubmissionService submissionService;

  public FoodSubmissionController(FoodSubmissionService submissionService) {
    this.submissionService = submissionService;
  }

  @PostMapping
  @Operation(summary = "Submit a custom food for admin review")
  public ResponseEntity<ApiResponse<FoodSubmissionResponse>> submit(
      @Valid @RequestBody CreateFoodSubmissionRequest request, Authentication authentication) {
    FoodSubmissionResponse response =
        submissionService.submitFood(CurrentUser.id(authentication), request);
    return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response));
  }

  @GetMapping
  @Operation(summary = "List my food submissions")
  public ApiResponse<List<FoodSubmissionResponse>> listMine(Authentication authentication) {
    return ApiResponse.success(submissionService.listMySubmissions(CurrentUser.id(authentication)));
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Cancel a pending food submission")
  public void cancel(@PathVariable UUID id, Authentication authentication) {
    submissionService.cancelMySubmission(CurrentUser.id(authentication), id);
  }
}
