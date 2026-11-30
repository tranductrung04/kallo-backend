package com.healthcare.kallo.dto.response.game;

import com.healthcare.kallo.model.game.enums.GameAdjustmentKind;
import java.time.Instant;
import java.util.UUID;

public record AdminPointsAdjustmentResponse(
    UUID adjustmentId,
    GameAdjustmentKind kind,
    int delta,
    PointsSnapshot before,
    PointsSnapshot after,
    boolean replayed,
    Instant createdAt) {

  public record PointsSnapshot(long allTime, long thisWeek) {}
}
