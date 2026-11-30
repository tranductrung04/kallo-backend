package com.healthcare.kallo.dto.response.game;

import com.healthcare.kallo.model.game.enums.GameAdjustmentKind;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

public record AdminAdjustmentHistoryItem(
    UUID id,
    UUID userId,
    UUID actorId,
    GameAdjustmentKind kind,
    Integer pointsDelta,
    LocalDate dateFrom,
    LocalDate dateTo,
    boolean resetLongest,
    String reason,
    UUID clientRequestId,
    Map<String, Object> beforeState,
    Map<String, Object> afterState,
    Instant createdAt) {}
