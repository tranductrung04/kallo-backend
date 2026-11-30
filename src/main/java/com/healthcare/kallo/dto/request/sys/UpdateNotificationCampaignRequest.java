package com.healthcare.kallo.dto.request.sys;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record UpdateNotificationCampaignRequest(
    @NotNull Integer version,
    @NotBlank @Size(max = 150) String name,
    UUID templateId,
    Map<String, String> variables,
    NotificationAudienceFilterRequest audience,
    @Size(max = 200) String titleVi,
    @Size(max = 1000) String bodyVi,
    @Size(max = 200) String titleEn,
    @Size(max = 1000) String bodyEn,
    @Size(max = 200) String pushTitleVi,
    @Size(max = 1000) String pushBodyVi,
    @Size(max = 200) String pushTitleEn,
    @Size(max = 1000) String pushBodyEn,
    @Size(max = 200) String deepLink,
    Instant scheduledAt,
    @Size(max = 500) String reason) {}
