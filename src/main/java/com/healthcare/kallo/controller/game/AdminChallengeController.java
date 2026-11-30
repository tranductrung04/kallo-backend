package com.healthcare.kallo.controller.game;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.game.AdminGameVersionedReasonRequest;
import com.healthcare.kallo.dto.request.game.CreateChallengeRequest;
import com.healthcare.kallo.dto.request.game.UpdateChallengeRequest;
import com.healthcare.kallo.dto.response.game.AdminChallengeResponse;
import com.healthcare.kallo.model.game.enums.ChallengeMetric;
import com.healthcare.kallo.model.game.enums.ChallengeTimeState;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.game.AdminChallengeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/challenges")
@Tag(name = "Admin Challenges", description = "Admin challenge management")
public class AdminChallengeController {
  private final AdminChallengeService challenges;

  public AdminChallengeController(AdminChallengeService challenges) {
    this.challenges = challenges;
  }

  @GetMapping
  @Operation(summary = "List and filter challenges")
  public ApiResponse<PageResponse<AdminChallengeResponse>> list(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) Boolean active,
      @RequestParam(required = false) ChallengeMetric metric,
      @RequestParam(required = false) ChallengeTimeState state,
      @RequestParam(defaultValue = "false") boolean includeStats,
      @RequestParam(defaultValue = "endDate,desc") String sort,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "100") int size) {
    return ApiResponse.success(
        challenges.list(q, active, metric, state, includeStats, sort, page, size));
  }

  @GetMapping("/{id}")
  @Operation(summary = "Get challenge detail with participation stats")
  public ApiResponse<AdminChallengeResponse> getDetail(@PathVariable UUID id) {
    return ApiResponse.success(challenges.getDetail(id));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Create a new challenge")
  public ApiResponse<AdminChallengeResponse> create(
      @Valid @RequestBody CreateChallengeRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        challenges.create(CurrentUser.id(authentication), request, httpRequest.getRemoteAddr()));
  }

  @PutMapping("/{id}")
  @Operation(summary = "Update a challenge")
  public ApiResponse<AdminChallengeResponse> update(
      @PathVariable UUID id,
      @Valid @RequestBody UpdateChallengeRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        challenges.update(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{id}/deactivate")
  @Operation(summary = "Deactivate a challenge")
  public ApiResponse<AdminChallengeResponse> deactivate(
      @PathVariable UUID id,
      @Valid @RequestBody AdminGameVersionedReasonRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        challenges.deactivate(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{id}/activate")
  @Operation(summary = "Activate a challenge")
  public ApiResponse<AdminChallengeResponse> activate(
      @PathVariable UUID id,
      @Valid @RequestBody AdminGameVersionedReasonRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        challenges.activate(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }
}
