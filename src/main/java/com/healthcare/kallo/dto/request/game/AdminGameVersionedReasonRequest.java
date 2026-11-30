package com.healthcare.kallo.dto.request.game;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AdminGameVersionedReasonRequest(
    @NotNull Integer version,
    @Size(max = 500) String reason) {}
