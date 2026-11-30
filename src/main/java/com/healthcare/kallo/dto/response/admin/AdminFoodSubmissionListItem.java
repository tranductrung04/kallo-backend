package com.healthcare.kallo.dto.response.admin;

import com.healthcare.kallo.model.food.enums.FoodSubmissionStatus;
import java.time.Instant;
import java.util.UUID;

public record AdminFoodSubmissionListItem(
    UUID id,
    UUID foodId,
    UUID userId,
    String userDisplayName,
    String foodName,
    FoodSubmissionStatus status,
    UUID publishedFoodId,
    Instant createdAt,
    Instant reviewedAt) {}
