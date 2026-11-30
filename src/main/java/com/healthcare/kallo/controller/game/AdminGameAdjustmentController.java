package com.healthcare.kallo.controller.game;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.game.AdjustPointsRequest;
import com.healthcare.kallo.dto.request.game.AdjustStreakRequest;
import com.healthcare.kallo.dto.request.game.PreviewStreakRequest;
import com.healthcare.kallo.dto.response.game.AdminAdjustmentHistoryItem;
import com.healthcare.kallo.dto.response.game.AdminPointTransactionItem;
import com.healthcare.kallo.dto.response.game.AdminPointsAdjustmentResponse;
import com.healthcare.kallo.dto.response.game.AdminStreakAdjustmentResponse;
import com.healthcare.kallo.dto.response.game.AdminUserGameStateResponse;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.game.AdminGameAdjustmentService;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/users/{userId}/game")
@Tag(name = "Admin Gamification Adjustments", description = "View user game state and perform audited point/streak adjustments")
public class AdminGameAdjustmentController {
  private final AdminGameAdjustmentService adjustments;

  public AdminGameAdjustmentController(AdminGameAdjustmentService adjustments) {
    this.adjustments = adjustments;
  }

  @GetMapping
  @Operation(summary = "Get user's gamification state, overrides, and recent adjustments")
  public ApiResponse<AdminUserGameStateResponse> getState(@PathVariable UUID userId) {
    return ApiResponse.success(adjustments.getUserGameState(userId));
  }

  @GetMapping("/point-transactions")
  @Operation(summary = "List user's point ledger transactions")
  public ApiResponse<PageResponse<AdminPointTransactionItem>> pointTransactions(
      @PathVariable UUID userId,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "50") int size) {
    return ApiResponse.success(adjustments.listPointTransactions(userId, page, size));
  }

  @GetMapping("/adjustments")
  @Operation(summary = "List admin gamification adjustments for a user")
  public ApiResponse<PageResponse<AdminAdjustmentHistoryItem>> adjustments(
      @PathVariable UUID userId,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "50") int size) {
    return ApiResponse.success(adjustments.listAdjustments(userId, page, size));
  }

  @PostMapping("/points-adjustments")
  @Operation(summary = "Adjust a user's points with idempotency and reason")
  public ResponseEntity<ApiResponse<AdminPointsAdjustmentResponse>> adjustPoints(
      @PathVariable UUID userId,
      @Valid @RequestBody AdjustPointsRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    AdminPointsAdjustmentResponse result =
        adjustments.adjustPoints(
            CurrentUser.id(authentication), userId, request, httpRequest.getRemoteAddr());
    HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
    return ResponseEntity.status(status).body(ApiResponse.success(result));
  }

  @PostMapping("/streak-adjustments/preview")
  @Operation(summary = "Preview a streak adjustment without mutating state")
  public ApiResponse<AdminStreakAdjustmentResponse> previewStreak(
      @PathVariable UUID userId,
      @Valid @RequestBody PreviewStreakRequest request,
      Authentication authentication) {
    return ApiResponse.success(
        adjustments.previewStreak(CurrentUser.id(authentication), userId, request));
  }

  @PostMapping("/streak-adjustments")
  @Operation(summary = "Grant/revoke streak days or clear overrides for a user")
  public ResponseEntity<ApiResponse<AdminStreakAdjustmentResponse>> adjustStreak(
      @PathVariable UUID userId,
      @Valid @RequestBody AdjustStreakRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    AdminStreakAdjustmentResponse result =
        adjustments.adjustStreak(
            CurrentUser.id(authentication), userId, request, httpRequest.getRemoteAddr());
    HttpStatus status = (!result.changed() || result.replayed()) ? HttpStatus.OK : HttpStatus.CREATED;
    return ResponseEntity.status(status).body(ApiResponse.success(result));
  }
}
