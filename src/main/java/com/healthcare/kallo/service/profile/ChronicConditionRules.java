package com.healthcare.kallo.service.profile;

import java.util.Locale;
import java.util.Set;

/** Shared classification of chronic condition codes that have hard-coded meal plan rules. */
public final class ChronicConditionRules {

  public static final String DIABETES = "DIABETES";
  public static final String DIABETES_T1 = "DIABETES_T1";
  public static final String DIABETES_T2 = "DIABETES_T2";
  public static final String HYPERTENSION = "HYPERTENSION";
  public static final String GOUT = "GOUT";
  public static final String CHRONIC_KIDNEY_DISEASE = "CHRONIC_KIDNEY_DISEASE";

  public enum MenuRuleEffect {
    HARD_FILTER,
    SOFT_PENALTY,
    NONE
  }

  private ChronicConditionRules() {}

  public static MenuRuleEffect effectOf(String code) {
    if (code == null || code.isBlank()) {
      return MenuRuleEffect.NONE;
    }
    return switch (code.trim().toUpperCase(Locale.ROOT)) {
      case DIABETES, DIABETES_T1, DIABETES_T2 -> MenuRuleEffect.HARD_FILTER;
      case HYPERTENSION, GOUT, CHRONIC_KIDNEY_DISEASE -> MenuRuleEffect.SOFT_PENALTY;
      default -> MenuRuleEffect.NONE;
    };
  }

  public static boolean hasMenuRules(String code) {
    return effectOf(code) != MenuRuleEffect.NONE;
  }

  public static boolean isDiabetes(Set<String> conditionCodes) {
    return containsCode(conditionCodes, DIABETES)
        || containsCode(conditionCodes, DIABETES_T1)
        || containsCode(conditionCodes, DIABETES_T2);
  }

  public static boolean containsCode(Set<String> codes, String target) {
    if (codes == null || target == null) {
      return false;
    }
    for (String code : codes) {
      if (code != null && code.trim().toUpperCase(Locale.ROOT).equals(target)) {
        return true;
      }
    }
    return false;
  }
}
