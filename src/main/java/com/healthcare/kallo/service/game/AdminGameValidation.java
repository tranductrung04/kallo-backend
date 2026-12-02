package com.healthcare.kallo.service.game;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.model.game.enums.ChallengeTimeState;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;

/** Shared validation, sorting, and audit diff helpers for admin gamification services. */
public final class AdminGameValidation {
  public static final ZoneId ADMIN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  private AdminGameValidation() {}

  public static String requireSingleLine(String value, String field, int minLen, int maxLen) {
    String trimmed = requireText(value, field, minLen, maxLen);
    if (trimmed.indexOf('\n') >= 0 || trimmed.indexOf('\r') >= 0) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of(field, "must not contain line breaks"));
    }
    return trimmed;
  }

  public static String requireText(String value, String field, int minLen, int maxLen) {
    if (value == null || value.isBlank()) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, Map.of(field, "must not be blank"));
    }
    String trimmed = value.trim();
    if (trimmed.length() < minLen || trimmed.length() > maxLen) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of(field, "length must be between " + minLen + " and " + maxLen));
    }
    return trimmed;
  }

  public static final Set<String> CANONICAL_BADGE_ICON_KEYS =
      Set.of(
          "book-open",
          "flame",
          "calendar",
          "crown",
          "users",
          "trophy",
          "badge-check",
          "target",
          "droplets",
          "dumbbell");

  private static final Map<String, String> LEGACY_BADGE_ICON_ALIASES =
      Map.ofEntries(
          Map.entry("first-log", "book-open"),
          Map.entry("streak-7", "flame"),
          Map.entry("streak-30", "calendar"),
          Map.entry("streak-100", "crown"),
          Map.entry("first-friend", "users"),
          Map.entry("challenger-1", "trophy"),
          Map.entry("challenger-5", "badge-check"),
          Map.entry("weight-goal-reached", "target"),
          Map.entry("local_fire_department", "flame"),
          Map.entry("water_drop", "droplets"),
          Map.entry("emoji_events", "trophy"),
          Map.entry("military_tech", "crown"),
          Map.entry("verified", "badge-check"),
          Map.entry("restaurant", "book-open"),
          Map.entry("directions_run", "dumbbell"));

  public static String normalizeOptionalIconKey(String value) {
    if (value == null) return null;
    String trimmed = value.trim();
    if (trimmed.isEmpty()) return null;
    if (trimmed.length() > 200) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("iconKey", "length must be at most 200"));
    }
    for (int i = 0; i < trimmed.length(); i++) {
      if (Character.isISOControl(trimmed.charAt(i))) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR, Map.of("iconKey", "must not contain control characters"));
      }
    }
    String lower = trimmed.toLowerCase(Locale.ROOT);
    return LEGACY_BADGE_ICON_ALIASES.getOrDefault(lower, lower);
  }

  public static String requireReason(String reason) {
    if (reason == null || reason.isBlank()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("reason", "must not be blank"));
    }
    String trimmed = reason.trim();
    if (trimmed.length() < 5 || trimmed.length() > 500) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("reason", "size must be between 5 and 500"));
    }
    if (trimmed.codePoints().distinct().count() <= 1) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("reason", "must not consist of a single repeated character"));
    }
    return trimmed;
  }

  public static void validatePage(int page, int size) {
    if (page < 0 || size < 1 || size > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
  }

  public static Sort parseSort(
      String sort,
      Set<String> allowedSorts,
      String defaultProperty,
      Sort.Direction defaultDirection,
      String tieBreakerProperty) {
    if (sort == null || sort.isBlank()) {
      return Sort.by(
          new Sort.Order(defaultDirection, defaultProperty), Sort.Order.asc(tieBreakerProperty));
    }
    String[] parts = sort.split(",", -1);
    if (parts.length > 2) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    String property = parts[0].trim();
    if (!allowedSorts.contains(property)) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    Sort.Direction direction =
        property.equals(defaultProperty) ? defaultDirection : Sort.Direction.ASC;
    if (parts.length == 2 && !parts[1].isBlank()) {
      String dir = parts[1].trim().toLowerCase(Locale.ROOT);
      if ("asc".equals(dir)) {
        direction = Sort.Direction.ASC;
      } else if ("desc".equals(dir)) {
        direction = Sort.Direction.DESC;
      } else {
        throw new BusinessException(ErrorCode.INVALID_PARAMETER);
      }
    }
    return Sort.by(new Sort.Order(direction, property), Sort.Order.asc(tieBreakerProperty));
  }

  public static ChallengeTimeState challengeState(
      LocalDate startDate, LocalDate endDate, LocalDate today) {
    if (startDate.isAfter(today)) {
      return ChallengeTimeState.UPCOMING;
    }
    if (endDate.isBefore(today)) {
      return ChallengeTimeState.ENDED;
    }
    return ChallengeTimeState.ONGOING;
  }

  public static Map<String, Object> diffMetadata(
      Map<String, Object> before, Map<String, Object> after) {
    Map<String, Object> changedBefore = new LinkedHashMap<>();
    Map<String, Object> changedAfter = new LinkedHashMap<>();
    for (String key : after.keySet()) {
      Object bVal = before.get(key);
      Object aVal = after.get(key);
      if (!Objects.equals(bVal, aVal)) {
        changedBefore.put(key, bVal);
        changedAfter.put(key, aVal);
      }
    }
    Map<String, Object> meta = new LinkedHashMap<>();
    meta.put("before", changedBefore);
    meta.put("after", changedAfter);
    return meta;
  }

  public static <T> com.healthcare.kallo.common.PageResponse<T> toPageResponse(Page<T> page) {
    return new com.healthcare.kallo.common.PageResponse<>(
        page.getContent(),
        page.getNumber(),
        page.getSize(),
        page.getTotalElements(),
        page.getTotalPages());
  }
}
