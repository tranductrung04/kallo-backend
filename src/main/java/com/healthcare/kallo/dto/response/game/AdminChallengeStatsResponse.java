package com.healthcare.kallo.dto.response.game;

import com.healthcare.kallo.model.game.enums.ChallengeStatus;
import com.healthcare.kallo.model.game.enums.ChallengeTimeState;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record AdminChallengeStatsResponse(
    UUID challengeId,
    Instant asOf,
    ChallengeTimeState state,
    long participants,
    Map<ChallengeStatus, Long> byStatus,
    long pendingExpiry,
    double completionRate,
    double finishedCompletionRate,
    Double avgHoursToComplete,
    Map<String, Long> activeProgressBuckets,
    List<AdminGameDailyCount> joinsByDay,
    List<AdminGameDailyCount> completionsByDay,
    long pointsAwarded,
    LinkedBadgeSummary linkedBadge) {

  public record LinkedBadgeSummary(UUID id, String code, long holders) {}
}
