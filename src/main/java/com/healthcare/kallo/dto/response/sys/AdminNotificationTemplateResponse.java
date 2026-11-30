package com.healthcare.kallo.dto.response.sys;

import java.time.Instant;
import java.util.UUID;

public record AdminNotificationTemplateResponse(
    UUID id,
    String code,
    String name,
    String description,
    String titleVi,
    String bodyVi,
    String titleEn,
    String bodyEn,
    String pushTitleVi,
    String pushBodyVi,
    String pushTitleEn,
    String pushBodyEn,
    String deepLink,
    boolean active,
    Integer version,
    UUID createdBy,
    UUID updatedBy,
    Instant createdAt,
    Instant updatedAt) {}
