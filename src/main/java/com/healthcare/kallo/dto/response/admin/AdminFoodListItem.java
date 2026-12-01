package com.healthcare.kallo.dto.response.admin;

import com.healthcare.kallo.model.food.enums.FoodCategory;
import com.healthcare.kallo.model.food.enums.FoodSource;
import com.healthcare.kallo.model.food.enums.NutritionMode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AdminFoodListItem(
    UUID id,
    String name,
    FoodCategory category,
    FoodSource source,
    NutritionMode nutritionMode,
    String defaultServingName,
    BigDecimal defaultServingGrams,
    BigDecimal caloriesPer100g,
    BigDecimal proteinPer100g,
    BigDecimal carbsPer100g,
    BigDecimal fatPer100g,
    Integer caloriesPerServing,
    Integer referencePriceVnd,
    String barcode,
    Integer vietfoodClassId,
    String imageUrl,
    boolean isVerified,
    boolean hasIngredients,
    boolean allergenReviewed,
    boolean hidden,
    Integer version,
    Instant createdAt,
    Instant updatedAt) {}
