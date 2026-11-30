package com.healthcare.kallo.dto.request.sys;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SendNotificationCampaignRequest(
    @NotNull Integer version,
    Boolean confirmLargeAudience,
    @NotBlank @Size(max = 500) String reason) {}
