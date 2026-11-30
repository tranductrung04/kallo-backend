package com.healthcare.kallo.dto.response.game;

import java.time.Instant;
import java.util.UUID;

public record AdminBadgeRecipientItem(
    UUID userId, String displayName, String email, Instant earnedAt) {}
