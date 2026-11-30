package com.healthcare.kallo.dto.response.admin;

import com.healthcare.kallo.model.food.enums.FoodCategory;
import com.healthcare.kallo.model.food.enums.FoodSource;
import com.healthcare.kallo.model.food.enums.FoodSubmissionStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record AdminFoodSubmissionDetail(
    UUID id,
    UUID foodId,
    UUID userId,
    String userDisplayName,
    FoodSubmissionStatus status,
    Map<String, Object> snapshot,
    UUID publishedFoodId,
    UUID reviewedBy,
    Instant reviewedAt,
    String rejectReason,
    Instant createdAt,
    List<SimilarFoodItem> similarFoods) {

  public record SimilarFoodItem(
      UUID id,
      String name,
      FoodCategory category,
      Integer caloriesPerServing,
      FoodSource source,
      boolean isVerified) {}
}
