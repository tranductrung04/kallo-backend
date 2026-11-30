package com.healthcare.kallo.dto.response.admin;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record AdminIngredientDetail(
    UUID id,
    String code,
    String name,
    BigDecimal caloriesPer100g,
    BigDecimal proteinPer100g,
    BigDecimal carbsPer100g,
    BigDecimal fatPer100g,
    BigDecimal sugarPer100g,
    BigDecimal fiberPer100g,
    boolean isAllergen,
    boolean isActive,
    Integer version,
    long foodCount,
    long affectedUserCount,
    int recalculatedFoodCount,
    Instant createdAt,
    Instant updatedAt) {}
