package com.healthcare.kallo.dto.response.admin;

import com.healthcare.kallo.service.profile.ChronicConditionRules.MenuRuleEffect;
import java.time.Instant;
import java.util.UUID;

public record AdminChronicConditionItem(
    UUID id,
    String code,
    String name,
    String description,
    boolean active,
    boolean hasMenuRules,
    MenuRuleEffect menuRuleEffect,
    Long userCount,
    Integer version,
    Instant createdAt,
    Instant updatedAt) {}
