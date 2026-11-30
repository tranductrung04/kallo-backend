package com.healthcare.kallo.controller.sys;

import com.healthcare.kallo.common.ApiResponse;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.sys.CreateNotificationCampaignRequest;
import com.healthcare.kallo.dto.request.sys.NotificationAudienceFilterRequest;
import com.healthcare.kallo.dto.request.sys.NotificationVersionedReasonRequest;
import com.healthcare.kallo.dto.request.sys.ScheduleNotificationCampaignRequest;
import com.healthcare.kallo.dto.request.sys.SendNotificationCampaignRequest;
import com.healthcare.kallo.dto.request.sys.UpdateNotificationCampaignRequest;
import com.healthcare.kallo.dto.response.sys.AdminNotificationAudienceEstimateResponse;
import com.healthcare.kallo.dto.response.sys.AdminNotificationAudienceOptionsResponse;
import com.healthcare.kallo.dto.response.sys.AdminNotificationCampaignResponse;
import com.healthcare.kallo.model.sys.enums.NotificationCampaignStatus;
import com.healthcare.kallo.security.auth.CurrentUser;
import com.healthcare.kallo.service.sys.AdminNotificationAudienceService;
import com.healthcare.kallo.service.sys.AdminNotificationCampaignService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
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
@RequestMapping("/api/admin/notifications")
@Tag(name = "Admin Notification Campaigns", description = "Targeted broadcasts, scheduling, audience estimation, and campaign history")
public class AdminNotificationCampaignController {
  private final AdminNotificationAudienceService audienceService;
  private final AdminNotificationCampaignService campaignService;

  public AdminNotificationCampaignController(
      AdminNotificationAudienceService audienceService,
      AdminNotificationCampaignService campaignService) {
    this.audienceService = audienceService;
    this.campaignService = campaignService;
  }

  @GetMapping("/audience-options")
  @Operation(summary = "Get available audience targeting options and safety settings")
  public ApiResponse<AdminNotificationAudienceOptionsResponse> audienceOptions() {
    return ApiResponse.success(audienceService.getAudienceOptions());
  }

  @PostMapping("/campaigns/estimate")
  @Operation(summary = "Estimate matching user and push device counts for an audience filter")
  public ApiResponse<AdminNotificationAudienceEstimateResponse> estimate(
      @Valid @RequestBody(required = false) NotificationAudienceFilterRequest filter) {
    return ApiResponse.success(audienceService.estimate(filter));
  }

  @GetMapping("/campaigns")
  @Operation(summary = "List and filter notification campaign history")
  public ApiResponse<PageResponse<AdminNotificationCampaignResponse>> list(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) NotificationCampaignStatus status,
      @RequestParam(required = false) UUID templateId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(defaultValue = "createdAt,desc") String sort,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    return ApiResponse.success(
        campaignService.list(q, status, templateId, from, to, sort, page, size));
  }

  @GetMapping("/campaigns/{id}")
  @Operation(summary = "Get notification campaign detail with delivery and live read stats")
  public ApiResponse<AdminNotificationCampaignResponse> detail(@PathVariable UUID id) {
    return ApiResponse.success(campaignService.getDetail(id));
  }

  @PostMapping("/campaigns")
  @Operation(summary = "Create, schedule, or immediately send a notification campaign")
  public ResponseEntity<ApiResponse<AdminNotificationCampaignResponse>> create(
      @Valid @RequestBody CreateNotificationCampaignRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    AdminNotificationCampaignResponse result =
        campaignService.create(
            CurrentUser.id(authentication), request, httpRequest.getRemoteAddr());
    HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
    return ResponseEntity.status(status).body(ApiResponse.success(result));
  }

  @PutMapping("/campaigns/{id}")
  @Operation(summary = "Update a DRAFT or SCHEDULED notification campaign")
  public ApiResponse<AdminNotificationCampaignResponse> update(
      @PathVariable UUID id,
      @Valid @RequestBody UpdateNotificationCampaignRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        campaignService.update(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }

  @PostMapping("/campaigns/{id}/schedule")
  @Operation(summary = "Schedule or reschedule a DRAFT/SCHEDULED campaign")
  public ApiResponse<AdminNotificationCampaignResponse> schedule(
      @PathVariable UUID id,
      @Valid @RequestBody ScheduleNotificationCampaignRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        campaignService.schedule(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }

  @PostMapping("/campaigns/{id}/send")
  @Operation(summary = "Send a DRAFT or SCHEDULED campaign immediately")
  public ApiResponse<AdminNotificationCampaignResponse> sendNow(
      @PathVariable UUID id,
      @Valid @RequestBody SendNotificationCampaignRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        campaignService.sendNow(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }

  @PostMapping("/campaigns/{id}/cancel")
  @Operation(summary = "Cancel a DRAFT or SCHEDULED campaign")
  public ApiResponse<AdminNotificationCampaignResponse> cancel(
      @PathVariable UUID id,
      @Valid @RequestBody NotificationVersionedReasonRequest request,
      Authentication authentication,
      HttpServletRequest httpRequest) {
    return ApiResponse.success(
        campaignService.cancel(
            CurrentUser.id(authentication), id, request, httpRequest.getRemoteAddr()));
  }
}
