package com.healthcare.kallo.dto.response.sys;

import com.healthcare.kallo.model.sys.enums.NotificationCampaignStatus;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AdminNotificationCampaignResponse(
    UUID id,
    UUID clientRequestId,
    UUID templateId,
    String name,
    NotificationCampaignStatus status,
    Map<String, Object> audienceFilter,
    Map<String, String> variables,
    String titleVi,
    String bodyVi,
    String titleEn,
    String bodyEn,
    String pushTitleVi,
    String pushBodyVi,
    String pushTitleEn,
    String pushBodyEn,
    String deepLink,
    Instant scheduledAt,
    Instant startedAt,
    Instant completedAt,
    Instant cancelledAt,
    String cancelReason,
    String reason,
    int estimatedUsers,
    int targetedUsers,
    int deliveredInApp,
    int pushDispatched,
    int suppressedCount,
    int duplicateCount,
    int failedCount,
    String failureSummary,
    Long livePushedCount,
    Long liveReadCount,
    Long liveDeletedCount,
    boolean replayed,
    Integer version,
    UUID createdBy,
    UUID updatedBy,
    UUID cancelledBy,
    Instant createdAt,
    Instant updatedAt) {}
