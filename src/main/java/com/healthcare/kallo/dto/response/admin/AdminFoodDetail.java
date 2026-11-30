package com.healthcare.kallo.dto.response.admin;

import com.healthcare.kallo.dto.response.food.FoodIngredientItemResponse;
import com.healthcare.kallo.model.food.enums.FoodCategory;
import com.healthcare.kallo.model.food.enums.FoodSource;
import com.healthcare.kallo.model.food.enums.NutritionMode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record AdminFoodDetail(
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
    BigDecimal sugarPer100g,
    BigDecimal fiberPer100g,
    Integer caloriesPerServing,
    BigDecimal proteinPerServing,
    BigDecimal carbsPerServing,
    BigDecimal fatPerServing,
    BigDecimal sugarPerServing,
    BigDecimal fiberPerServing,
    String imageUrl,
    String barcode,
    Integer vietfoodClassId,
    List<String> suitableMealTypes,
    Integer referencePriceVnd,
    List<Double> featureVector,
    boolean isVerified,
    Instant allergenReviewedAt,
    Instant deletedAt,
    Integer version,
    long savedMealPlanCount,
    long foodLogCount,
    List<FoodIngredientItemResponse> ingredients,
    List<String> allergens,
    Instant createdAt,
    Instant updatedAt) {}
