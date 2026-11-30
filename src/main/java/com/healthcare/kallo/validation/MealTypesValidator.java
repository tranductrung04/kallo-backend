package com.healthcare.kallo.validation;

import com.healthcare.kallo.model.food.enums.MealType;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.List;

public class MealTypesValidator implements ConstraintValidator<ValidMealTypes, List<String>> {
  @Override
  public boolean isValid(List<String> values, ConstraintValidatorContext context) {
    if (values == null || values.isEmpty()) {
      return true;
    }
    for (String value : values) {
      if (value == null || value.isBlank()) {
        return false;
      }
      try {
        MealType.valueOf(value.trim());
      } catch (IllegalArgumentException e) {
        return false;
      }
    }
    return true;
  }
}
