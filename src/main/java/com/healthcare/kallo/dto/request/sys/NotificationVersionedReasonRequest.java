package com.healthcare.kallo.dto.request.sys;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = true)
public record NotificationVersionedReasonRequest(
    @NotNull Integer version, @Size(max = 500) String reason) {}
