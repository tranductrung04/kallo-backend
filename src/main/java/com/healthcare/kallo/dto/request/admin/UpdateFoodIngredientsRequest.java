package com.healthcare.kallo.dto.request.admin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.healthcare.kallo.model.food.enums.NutritionMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record UpdateFoodIngredientsRequest(
    @NotNull Integer version,
    @NotNull NutritionMode nutritionMode,
    Boolean allergenReviewed,
    Boolean confirmAllergenRemoval,
    @NotNull @Size(max = 100) List<@Valid IngredientLine> items) {

  public UpdateFoodIngredientsRequest {
    if (allergenReviewed == null) allergenReviewed = Boolean.FALSE;
    if (confirmAllergenRemoval == null) confirmAllergenRemoval = Boolean.FALSE;
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  public record IngredientLine(
      @NotNull UUID ingredientId,
      @DecimalMin("0.1") @DecimalMax("10000.0") BigDecimal quantityGrams) {}
}
