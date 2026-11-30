package com.healthcare.kallo.dto.response.food;

import com.healthcare.kallo.model.food.enums.FoodSubmissionStatus;
import java.time.Instant;
import java.util.UUID;

public record FoodSubmissionResponse(
    UUID id,
    UUID foodId,
    String foodName,
    FoodSubmissionStatus status,
    UUID publishedFoodId,
    String rejectReason,
    Instant createdAt,
    Instant reviewedAt) {}
