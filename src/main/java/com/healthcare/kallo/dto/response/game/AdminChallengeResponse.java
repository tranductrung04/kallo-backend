package com.healthcare.kallo.dto.response.game;

import com.healthcare.kallo.model.game.enums.ChallengeMetric;
import com.healthcare.kallo.model.game.enums.ChallengeTimeState;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record AdminChallengeResponse(
    UUID id,
    String title,
    String description,
    ChallengeMetric metric,
    int target,
    int targetValue,
    LocalDate startDate,
    LocalDate endDate,
    int pointsReward,
    UUID badgeId,
    boolean active,
    ChallengeTimeState state,
    boolean locked,
    Long participantCount,
    Long completedCount,
    Integer version,
    Instant createdAt,
    Instant updatedAt) {}
