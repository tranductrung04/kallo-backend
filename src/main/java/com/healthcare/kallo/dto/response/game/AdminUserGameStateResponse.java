package com.healthcare.kallo.dto.response.game;

import com.healthcare.kallo.model.game.enums.StreakOverrideKind;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record AdminUserGameStateResponse(
    UUID userId,
    PointsState points,
    StreakState streak,
    long badgesEarned,
    List<AdminAdjustmentHistoryItem> recentAdjustments) {

  public record PointsState(
      long allTime, long thisWeek, LocalDate weekStart, LocalDate weekEnd) {}

  public record StreakState(
      int current,
      int longest,
      LocalDate lastCompletedDate,
      boolean todayCompleted,
      boolean atRisk,
      List<StreakOverrideItem> overrides) {}

  public record StreakOverrideItem(LocalDate date, StreakOverrideKind kind) {}
}
