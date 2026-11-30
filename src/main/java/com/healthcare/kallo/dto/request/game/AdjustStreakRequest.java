package com.healthcare.kallo.dto.request.game;

import com.healthcare.kallo.model.game.enums.StreakAdjustmentOp;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

public record AdjustStreakRequest(
    @NotNull UUID clientRequestId,
    @NotNull StreakAdjustmentOp op,
    @NotNull LocalDate from,
    @NotNull LocalDate to,
    Boolean resetLongest,
    @NotBlank @Size(max = 500) String reason) {}
