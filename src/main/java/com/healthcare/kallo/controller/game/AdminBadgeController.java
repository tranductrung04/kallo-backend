package com.healthcare.kallo.controller.game;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.game.AdminGameVersionedReasonRequest;
import com.healthcare.kallo.dto.request.game.CreateBadgeRequest;
import com.healthcare.kallo.dto.request.game.UpdateBadgeRequest;
import com.healthcare.kallo.dto.response.game.AdminBadgeResponse;
import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.game.AdminBadgeService;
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
@RequestMapping("/api/admin/badges")
@Tag(name = "Admin Badges", description = "Admin badge catalog management")
public class AdminBadgeController {
  private final AdminBadgeService badges;

  public AdminBadgeController(AdminBadgeService badges) {
    this.badges = badges;
  }

  @GetMapping
  @Operation(summary = "List and filter badges")
  public ApiResponse<PageResponse<AdminBadgeResponse>> list(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) Boolean active,
      @RequestParam(required = false) BadgeRuleType ruleType,
      @RequestParam(defaultValue = "false") boolean includeStats,
      @RequestParam(defaultValue = "sortOrder,asc") String sort,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "100") int size) {
    return ApiResponse.success(badges.list(q, active, ruleType, includeStats, sort, page, size));
  }

  @GetMapping("/{id}")
  @Operation(summary = "Get badge detail with earned count and linked challenges")
  public ApiResponse<AdminBadgeResponse> getDetail(@PathVariable UUID id) {
    return ApiResponse.success(badges.getDetail(id));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Create a new badge")
  public ApiResponse<AdminBadgeResponse> create(
      @Valid @RequestBody CreateBadgeRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        badges.create(CurrentUser.id(authentication), request, httpRequest.getRemoteAddr()));
  }

  @PutMapping("/{id}")
  @Operation(summary = "Update badge metadata and rules")
  public ApiResponse<AdminBadgeResponse> update(
      @PathVariable UUID id,
      @Valid @RequestBody UpdateBadgeRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        badges.update(CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{id}/deactivate")
  @Operation(summary = "Deactivate a badge")
  public ApiResponse<AdminBadgeResponse> deactivate(
      @PathVariable UUID id,
      @Valid @RequestBody AdminGameVersionedReasonRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        badges.deactivate(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }

  @PostMapping("/{id}/activate")
  @Operation(summary = "Activate a badge")
  public ApiResponse<AdminBadgeResponse> activate(
      @PathVariable UUID id,
      @Valid @RequestBody AdminGameVersionedReasonRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        badges.activate(CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }
}
