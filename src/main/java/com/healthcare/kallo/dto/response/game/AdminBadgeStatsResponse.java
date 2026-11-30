package com.healthcare.kallo.dto.response.game;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AdminBadgeStatsResponse(
    UUID badgeId,
    Instant asOf,
    long earnedCount,
    long earnedInPeriod,
    long activeUsers,
    double holderRate,
    Instant firstEarnedAt,
    Instant lastEarnedAt,
    long pointsAwarded,
    List<AdminGameDailyCount> earnedByDay,
    List<LinkedChallengeItem> linkedChallenges) {

  public record LinkedChallengeItem(UUID id, String title) {}
}
