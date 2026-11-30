package com.healthcare.kallo.dto.response.game;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AdminGameOverviewResponse(
    Instant asOf,
    BadgeSummary badges,
    ChallengeSummary challenges,
    ParticipationSummary participation,
    List<TopBadge> topBadges,
    List<TopChallenge> topChallenges,
    List<AdminGameDailyCount> badgeAwardsByDay) {

  public record BadgeSummary(
      long total, long active, long awardedTotal, long awardedInPeriod) {}

  public record ChallengeSummary(
      long total, long active, long upcoming, long ongoing, long ended) {}

  public record ParticipationSummary(
      long participantUsers,
      long participations,
      long active,
      long completed,
      long expired,
      long pendingExpiry,
      double completionRate,
      double finishedCompletionRate) {}

  public record TopBadge(UUID id, String code, String name, long earnedCount) {}

  public record TopChallenge(
      UUID id, String title, long participants, double completionRate) {}
}
