package com.healthcare.kallo.dto.response.admin;

import com.healthcare.kallo.model.act.enums.ActivityCategory;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record AdminActivityTypeDetail(
    String code,
    String nameVi,
    ActivityCategory category,
    BigDecimal metLight,
    BigDecimal metModerate,
    BigDecimal metVigorous,
    boolean hasDistance,
    int sortOrder,
    boolean active,
    String imageUrl,
    boolean core,
    List<String> aliases,
    long usageCount,
    long distinctUsers,
    Instant lastUsedAt,
    Integer version,
    Instant updatedAt) {}
