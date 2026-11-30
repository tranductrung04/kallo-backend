package com.healthcare.kallo.dto.request.game;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record AdjustPointsRequest(
    @NotNull UUID clientRequestId,
    @NotNull Integer delta,
    @NotBlank @Size(max = 500) String reason) {}
