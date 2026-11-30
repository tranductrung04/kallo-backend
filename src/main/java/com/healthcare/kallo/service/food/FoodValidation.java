package com.healthcare.kallo.service.food;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.model.food.enums.MealType;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public final class FoodValidation {

  public static final BigDecimal MIN_SERVING_GRAMS = new BigDecimal("1.0");
  public static final BigDecimal MAX_SERVING_GRAMS = new BigDecimal("5000.0");
  public static final BigDecimal MAX_CALORIES_PER_100G = new BigDecimal("950.0");
  public static final BigDecimal MAX_MACROS_SUM = new BigDecimal("105.0");
  public static final BigDecimal MAX_NUMERIC_5_1 = new BigDecimal("9999.9");
  public static final Pattern BARCODE_PATTERN = Pattern.compile("^[0-9A-Za-z-]{3,64}$");
  public static final Pattern INGREDIENT_CODE_PATTERN = Pattern.compile("^[A-Z0-9_]{2,50}$");
  private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");
  private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");

  private FoodValidation() {}

  public static void validatePer100gIngredientNutrition(
      BigDecimal calories,
      BigDecimal protein,
      BigDecimal carbs,
      BigDecimal fat,
      BigDecimal sugar,
      BigDecimal fiber) {
    if (calories == null
        || calories.compareTo(BigDecimal.ZERO) < 0
        || calories.compareTo(MAX_CALORIES_PER_100G) > 0) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("caloriesPer100g", "must be between 0 and 950"));
    }
    if (protein == null || protein.compareTo(BigDecimal.ZERO) < 0) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("proteinPer100g", "must be >= 0"));
    }
    if (carbs == null || carbs.compareTo(BigDecimal.ZERO) < 0) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("carbsPer100g", "must be >= 0"));
    }
    if (fat == null || fat.compareTo(BigDecimal.ZERO) < 0) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("fatPer100g", "must be >= 0"));
    }
    BigDecimal normalizedSugar = sugar == null ? BigDecimal.ZERO : sugar;
    BigDecimal normalizedFiber = fiber == null ? BigDecimal.ZERO : fiber;
    if (normalizedSugar.compareTo(BigDecimal.ZERO) < 0) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("sugarPer100g", "must be >= 0"));
    }
    if (normalizedFiber.compareTo(BigDecimal.ZERO) < 0) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("fiberPer100g", "must be >= 0"));
    }
    BigDecimal macroSum = protein.add(carbs).add(fat);
    if (macroSum.compareTo(MAX_MACROS_SUM) > 0) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("macros", "protein + carbs + fat per 100g must not exceed 105"));
    }
  }

  public static void validatePer100gNutrition(
      BigDecimal calories,
      BigDecimal protein,
      BigDecimal carbs,
      BigDecimal fat,
      BigDecimal sugar,
      BigDecimal fiber) {
    validatePer100gIngredientNutrition(calories, protein, carbs, fat, sugar, fiber);
    BigDecimal normalizedSugar = sugar == null ? BigDecimal.ZERO : sugar;
    if (normalizedSugar.compareTo(carbs) > 0) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("sugarPer100g", "sugarPer100g must not exceed carbsPer100g"));
    }
  }

  public static void validateServingGrams(BigDecimal servingGrams) {
    if (servingGrams == null
        || servingGrams.compareTo(MIN_SERVING_GRAMS) < 0
        || servingGrams.compareTo(MAX_SERVING_GRAMS) > 0) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("defaultServingGrams", "must be between 1 and 5000"));
    }
  }

  public static List<String> validateAndNormalizeMealTypes(List<String> mealTypes) {
    if (mealTypes == null || mealTypes.isEmpty()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("suitableMealTypes", "must contain at least 1 meal type"));
    }
    Set<String> normalized = new LinkedHashSet<>();
    for (String item : mealTypes) {
      if (item == null || item.isBlank()) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR,
            Map.of("suitableMealTypes", "must contain valid meal types"));
      }
      try {
        MealType parsed = MealType.valueOf(item.trim());
        normalized.add(parsed.name());
      } catch (IllegalArgumentException e) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR,
            Map.of("suitableMealTypes", "invalid meal type: " + item));
      }
    }
    return new ArrayList<>(normalized);
  }

  public static List<Double> validateAndNormalizeFeatureVector(List<Double> featureVector) {
    if (featureVector == null) {
      return new ArrayList<>(List.of(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0));
    }
    if (featureVector.size() != 12) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("featureVector", "must contain exactly 12 elements"));
    }
    List<Double> result = new ArrayList<>(12);
    for (Double val : featureVector) {
      if (val == null || !Double.isFinite(val) || val < 0.0 || val > 1.0) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR,
            Map.of("featureVector", "each element must be within [0, 1]"));
      }
      result.add(val);
    }
    return result;
  }

  public static String normalizeAndValidateBarcode(String barcode) {
    if (barcode == null || barcode.isBlank()) {
      return null;
    }
    String trimmed = barcode.trim();
    if (!BARCODE_PATTERN.matcher(trimmed).matches()) {
      throw new BusinessException(ErrorCode.INVALID_BARCODE);
    }
    return trimmed;
  }

  public static String normalizeIngredientCode(String code) {
    if (code == null || code.isBlank()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("code", "must not be blank"));
    }
    String trimmed = code.trim();
    if (!INGREDIENT_CODE_PATTERN.matcher(trimmed).matches()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("code", "must match UPPER_SNAKE format (^[A-Z0-9_]{2,50}$)"));
    }
    return trimmed;
  }

  public static String normalizeUnaccented(String raw) {
    if (raw == null) {
      return "";
    }
    String replaced = raw.trim().replace('_', ' ').replace('-', ' ');
    String decomposed = Normalizer.normalize(replaced, Normalizer.Form.NFD);
    String unaccented =
        COMBINING_MARKS
            .matcher(decomposed)
            .replaceAll("")
            .replace('đ', 'd')
            .replace('Đ', 'D');
    return MULTI_SPACE.matcher(unaccented.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
  }
}
