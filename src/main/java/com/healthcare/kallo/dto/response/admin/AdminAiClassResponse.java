package com.healthcare.kallo.dto.response.admin;

import java.time.Instant;
import java.util.UUID;

public record AdminAiClassResponse(
    Integer classId,
    String label,
    UUID foodId,
    String foodName,
    boolean menuRoleSpecial,
    String warning,
    Instant updatedAt) {}
