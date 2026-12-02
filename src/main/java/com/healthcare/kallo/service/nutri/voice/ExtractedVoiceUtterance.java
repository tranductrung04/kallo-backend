package com.healthcare.kallo.service.nutri.voice;

import com.healthcare.kallo.model.food.enums.MealType;
import java.math.BigDecimal;
import java.util.List;

public record ExtractedVoiceUtterance(
    MealType inferredMealType,
    List<ExtractedVoiceFood> items) {

  public record ExtractedVoiceFood(
      String rawPhrase,
      String foodQuery,
      BigDecimal quantity,
      String unit,
      BigDecimal explicitGrams) {}
}
