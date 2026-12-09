package com.healthcare.kallo.dto.response.admin;

import com.healthcare.kallo.model.act.enums.ActivityCategory;
import java.math.BigDecimal;
import java.time.Instant;

public record AdminActivityTypeItem(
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
    Long usageCount,
    Integer version,
    Instant updatedAt) {}
