package com.healthcare.kallo.dto.request.admin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.healthcare.kallo.model.food.enums.FoodCategory;
import com.healthcare.kallo.validation.ValidMealTypes;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AdminFoodRequest(
    @NotBlank @Size(max = 255) String name,
    @NotNull FoodCategory category,
    @NotBlank @Size(max = 100) String defaultServingName,
    @NotNull @DecimalMin("1.0") @DecimalMax("5000.0") BigDecimal defaultServingGrams,
    @NotNull @Valid NutritionPer100gRequest per100g,
    @NotEmpty @ValidMealTypes List<String> suitableMealTypes,
    @Min(0) Integer referencePriceVnd,
    @Size(max = 64) String barcode,
    @Size(min = 12, max = 12) List<Double> featureVector,
    String imageUrl,
    Integer version) {}
