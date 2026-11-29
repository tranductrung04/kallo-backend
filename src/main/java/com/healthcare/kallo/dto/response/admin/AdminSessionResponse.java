package com.healthcare.kallo.dto.response.admin;

import java.time.Instant;
import java.util.UUID;

public record AdminSessionResponse(
    UUID familyId,
    Instant startedAt,
    Instant lastRefreshedAt,
    Instant expiresAt,
    String deviceInfo) {}
