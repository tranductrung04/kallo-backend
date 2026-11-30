package com.healthcare.kallo.dto.response.game;

import com.healthcare.kallo.model.game.enums.ChallengeStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record AdminChallengeParticipantItem(
    UUID userId,
    String displayName,
    String email,
    ChallengeStatus status,
    int progress,
    Instant joinedAt,
    LocalDate joinedLocalDate,
    Instant completedAt) {}
