package com.healthcare.kallo.dto.response.nutri;

import com.healthcare.kallo.model.food.enums.MealType;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record VoiceFoodParseResponse(
    String transcript,
    MealType inferredMealType,
    String parserMode,
    List<ParsedVoiceFoodItem> items) {

  public record VoiceFoodCandidate(
      UUID foodId,
      String foodName,
      String defaultServingName,
      BigDecimal defaultServingGrams,
      BigDecimal caloriesPer100g,
      BigDecimal proteinPer100g,
      BigDecimal carbsPer100g,
      BigDecimal fatPer100g,
      boolean hasAllergyWarning,
      List<AllergicIngredientWarning> allergicIngredients) {}

  public record ParsedVoiceFoodItem(
      String rawPhrase,
      String query,
      BigDecimal quantity,
      String unit,
      BigDecimal estimatedServingGrams,
      double confidence,
      boolean matched,
      UUID foodId,
      String foodName,
      String defaultServingName,
      BigDecimal defaultServingGrams,
      BigDecimal caloriesPer100g,
      BigDecimal proteinPer100g,
      BigDecimal carbsPer100g,
      BigDecimal fatPer100g,
      Integer estimatedCalories,
      BigDecimal estimatedProteinG,
      BigDecimal estimatedCarbsG,
      BigDecimal estimatedFatG,
      boolean hasAllergyWarning,
      List<AllergicIngredientWarning> allergicIngredients,
      List<VoiceFoodCandidate> candidates) {}
}
