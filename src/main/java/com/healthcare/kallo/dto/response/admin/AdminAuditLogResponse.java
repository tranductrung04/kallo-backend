package com.healthcare.kallo.dto.response.admin;

import com.healthcare.kallo.model.admin.enums.AdminAction;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AdminAuditLogResponse(
    UUID id,
    UUID actorId,
    AdminAction action,
    String targetType,
    UUID targetId,
    String targetKey,
    String reason,
    Map<String, Object> metadata,
    String ipAddress,
    String requestId,
    Instant createdAt) {}
