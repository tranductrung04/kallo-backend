package com.healthcare.kallo.dto.response.game;

import com.healthcare.kallo.model.game.enums.PointSource;
import java.time.Instant;
import java.util.UUID;

public record AdminPointTransactionItem(
    UUID id, int points, PointSource sourceType, UUID sourceId, Instant occurredAt) {}
