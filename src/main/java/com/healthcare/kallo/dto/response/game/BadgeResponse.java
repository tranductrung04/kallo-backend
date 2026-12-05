package com.healthcare.kallo.dto.response.game;

import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import java.time.Instant;
import java.util.UUID;

public record BadgeResponse(
    UUID id,
    String name,
    String description,
    BadgeRuleType ruleType,
    Integer threshold,
    int points,
    boolean earned,
    Instant earnedAt) {}
