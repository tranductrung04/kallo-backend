package com.healthcare.kallo.dto.request.sys;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record ScheduleNotificationCampaignRequest(
    @NotNull Integer version,
    @NotNull Instant scheduledAt,
    @NotBlank @Size(max = 500) String reason) {}
