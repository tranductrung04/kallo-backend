package com.healthcare.kallo.controller.game;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.response.game.AdminBadgeRecipientItem;
import com.healthcare.kallo.dto.response.game.AdminBadgeStatsResponse;
import com.healthcare.kallo.dto.response.game.AdminChallengeParticipantItem;
import com.healthcare.kallo.dto.response.game.AdminChallengeStatsResponse;
import com.healthcare.kallo.dto.response.game.AdminGameOverviewResponse;
import com.healthcare.kallo.model.game.enums.ChallengeStatus;
import com.healthcare.kallo.service.game.AdminGameStatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin Gamification Stats", description = "Gamification overview, statistics, recipients, and participants")
public class AdminGameStatsController {
  private final AdminGameStatsService statsService;

  public AdminGameStatsController(AdminGameStatsService statsService) {
    this.statsService = statsService;
  }

  @GetMapping("/gamification/overview")
  @Operation(summary = "Get gamification overview statistics")
  public ApiResponse<AdminGameOverviewResponse> overview(
      @RequestParam(defaultValue = "30") int days) {
    return ApiResponse.success(statsService.getOverview(days));
  }

  @GetMapping("/badges/{id}/stats")
  @Operation(summary = "Get statistics for a badge")
  public ApiResponse<AdminBadgeStatsResponse> badgeStats(
      @PathVariable UUID id, @RequestParam(defaultValue = "30") int days) {
    return ApiResponse.success(statsService.getBadgeStats(id, days));
  }

  @GetMapping("/badges/{id}/recipients")
  @Operation(summary = "List users who earned a badge")
  public ApiResponse<PageResponse<AdminBadgeRecipientItem>> badgeRecipients(
      @PathVariable UUID id,
      @RequestParam(required = false) String q,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "50") int size) {
    return ApiResponse.success(statsService.listBadgeRecipients(id, q, from, to, page, size));
  }

  @GetMapping("/challenges/{id}/stats")
  @Operation(summary = "Get statistics for a challenge")
  public ApiResponse<AdminChallengeStatsResponse> challengeStats(
      @PathVariable UUID id, @RequestParam(defaultValue = "30") int days) {
    return ApiResponse.success(statsService.getChallengeStats(id, days));
  }

  @GetMapping("/challenges/{id}/participants")
  @Operation(summary = "List participants in a challenge")
  public ApiResponse<PageResponse<AdminChallengeParticipantItem>> challengeParticipants(
      @PathVariable UUID id,
      @RequestParam(required = false) ChallengeStatus status,
      @RequestParam(required = false) String q,
      @RequestParam(defaultValue = "joinedAt,desc") String sort,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "50") int size) {
    return ApiResponse.success(
        statsService.listChallengeParticipants(id, status, q, sort, page, size));
  }
}
