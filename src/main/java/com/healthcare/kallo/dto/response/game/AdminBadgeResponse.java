package com.healthcare.kallo.dto.response.game;

import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record AdminBadgeResponse(
    UUID id,
    String code,
    String name,
    String description,
    String iconKey,
    BadgeRuleType ruleType,
    Integer threshold,
    int points,
    boolean active,
    int sortOrder,
    boolean ruleSupported,
    boolean locked,
    Long earnedCount,
    Long linkedChallengeCount,
    List<LinkedChallenge> linkedChallenges,
    Integer version,
    Instant createdAt,
    Instant updatedAt) {

  public record LinkedChallenge(
      UUID id, String title, boolean active, LocalDate startDate, LocalDate endDate) {}
}
