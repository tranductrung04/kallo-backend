package com.healthcare.kallo.service.game;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import java.util.Map;

/** Single source of truth for badge rule support and threshold constraints. */
public final class BadgeRuleCatalog {
  private static final int MAX_THRESHOLD = 10_000;

  private BadgeRuleCatalog() {}

  public static boolean isSupported(BadgeRuleType type) {
    return type != null && type != BadgeRuleType.WEIGHT_GOAL_REACHED;
  }

  public static void validateRuleAndThreshold(BadgeRuleType type, Integer threshold) {
    if (type == null) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, Map.of("ruleType", "must not be null"));
    }
    switch (type) {
      case FIRST_LOG -> {
        if (threshold == null || threshold != 1) {
          throw new BusinessException(
              ErrorCode.VALIDATION_ERROR,
              Map.of("threshold", "FIRST_LOG requires threshold equal to 1"));
        }
      }
      case STREAK_DAYS, FRIENDS_COUNT, CHALLENGES_COMPLETED -> {
        if (threshold == null || threshold < 1 || threshold > MAX_THRESHOLD) {
          throw new BusinessException(
              ErrorCode.VALIDATION_ERROR,
              Map.of("threshold", "threshold must be between 1 and " + MAX_THRESHOLD));
        }
      }
      case WEIGHT_GOAL_REACHED, CHALLENGE -> {
        if (threshold != null) {
          throw new BusinessException(
              ErrorCode.VALIDATION_ERROR,
              Map.of("threshold", "threshold must be null for " + type.name()));
        }
      }
    }
  }
}
