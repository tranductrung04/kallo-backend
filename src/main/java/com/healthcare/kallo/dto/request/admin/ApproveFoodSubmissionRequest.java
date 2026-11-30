package com.healthcare.kallo.dto.request.admin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.healthcare.kallo.dto.request.admin.UpdateFoodIngredientsRequest.IngredientLine;
import com.healthcare.kallo.model.food.enums.NutritionMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ApproveFoodSubmissionRequest(
    @NotNull @Valid AdminFoodRequest food,
    @NotNull NutritionMode nutritionMode,
    Boolean allergenReviewed,
    Boolean copySourceImage,
    @NotNull @Size(max = 100) List<@Valid IngredientLine> items) {

  public ApproveFoodSubmissionRequest {
    if (allergenReviewed == null) allergenReviewed = Boolean.FALSE;
    if (copySourceImage == null) copySourceImage = Boolean.FALSE;
  }
}
