package com.healthcare.kallo.dto.response.game;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record AdminStreakAdjustmentResponse(
    UUID adjustmentId,
    boolean changed,
    StreakSnapshot before,
    StreakSnapshot after,
    List<BadgeRef> badgesGranted,
    List<BadgeRef> badgesWouldBeGranted,
    boolean replayed,
    Instant createdAt) {

  public record StreakSnapshot(int current, int longest, LocalDate lastCompletedDate) {}

  public record BadgeRef(UUID id, String code) {}
}
