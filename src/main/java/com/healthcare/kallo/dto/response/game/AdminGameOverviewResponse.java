package com.healthcare.kallo.dto.response.game;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AdminGameOverviewResponse(
    Instant asOf,
    BadgeSummary badges,
    List<TopBadge> topBadges,
    List<AdminGameDailyCount> badgeAwardsByDay) {

  public record BadgeSummary(
      long total, long active, long awardedTotal, long awardedInPeriod) {}

  public record TopBadge(UUID id, String code, String name, long earnedCount) {}
}
