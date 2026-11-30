package com.healthcare.kallo.dto.request.game;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.healthcare.kallo.model.game.enums.StreakAdjustmentOp;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

@JsonIgnoreProperties(ignoreUnknown = true)
public record PreviewStreakRequest(
    @NotNull StreakAdjustmentOp op,
    @NotNull LocalDate from,
    @NotNull LocalDate to,
    Boolean resetLongest) {}
