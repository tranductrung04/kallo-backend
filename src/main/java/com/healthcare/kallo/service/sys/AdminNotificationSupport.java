package com.healthcare.kallo.service.sys;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.sys.NotificationAudienceFilterRequest;
import com.healthcare.kallo.model.profile.enums.GoalType;
import com.healthcare.kallo.model.sys.enums.DevicePlatform;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.ZoneId;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;

/** Validation, rendering, pagination, and hashing helpers for admin notifications. */
public final class AdminNotificationSupport {
  public static final ZoneId ADMIN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z][A-Z0-9_]{1,49}$");
  private static final Pattern PLACEHOLDER_PATTERN =
      Pattern.compile("\\{\\{\\s*([A-Za-z0-9_]+)\\s*\\}\\}");
  private static final Set<String> FORBIDDEN_HEALTH_KEYS =
      Set.of(
          "weight",
          "weightkg",
          "targetweight",
          "height",
          "heightcm",
          "calories",
          "calorie",
          "bmi",
          "tdee",
          "bmr",
          "conditions",
          "allergies",
          "glucose",
          "blood");

  private AdminNotificationSupport() {}

  public static String requireCode(String code) {
    if (code == null || code.isBlank()) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, Map.of("code", "must not be blank"));
    }
    String trimmed = code.trim();
    if (!CODE_PATTERN.matcher(trimmed).matches()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("code", "code must match ^[A-Z][A-Z0-9_]{1,49}$"));
    }
    return trimmed;
  }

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
    rejectForbiddenPlaceholders(trimmed, field);
    return trimmed;
  }

  public static String normalizeOptionalText(String value, String field, int maxLen) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String trimmed = value.trim();
    if (trimmed.length() > maxLen) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of(field, "length must be at most " + maxLen));
    }
    rejectForbiddenPlaceholders(trimmed, field);
    return trimmed;
  }

  public static String normalizeOptionalSingleLine(String value, String field, int maxLen) {
    String trimmed = normalizeOptionalText(value, field, maxLen);
    if (trimmed != null && (trimmed.indexOf('\n') >= 0 || trimmed.indexOf('\r') >= 0)) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of(field, "must not contain line breaks"));
    }
    return trimmed;
  }

  public static String normalizeDeepLink(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String trimmed = value.trim();
    if (trimmed.length() > 200) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("deepLink", "length must be at most 200"));
    }
    for (int i = 0; i < trimmed.length(); i++) {
      if (Character.isISOControl(trimmed.charAt(i))) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR, Map.of("deepLink", "must not contain control characters"));
      }
    }
    return trimmed;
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

  public static void validateVariables(Map<String, String> variables) {
    if (variables == null || variables.isEmpty()) {
      return;
    }
    for (Map.Entry<String, String> entry : variables.entrySet()) {
      if (entry.getKey() == null || entry.getKey().isBlank()) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR, Map.of("variables", "variable key must not be blank"));
      }
      if (FORBIDDEN_HEALTH_KEYS.contains(entry.getKey().trim().toLowerCase(Locale.ROOT))) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR,
            Map.of("variables", "health data placeholder is not allowed: " + entry.getKey()));
      }
    }
  }

  public static void rejectForbiddenPlaceholders(String text, String field) {
    Matcher m = PLACEHOLDER_PATTERN.matcher(text);
    while (m.find()) {
      String key = m.group(1).toLowerCase(Locale.ROOT);
      if (FORBIDDEN_HEALTH_KEYS.contains(key)) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR,
            Map.of(field, "health data placeholder is not allowed: " + m.group(1)));
      }
    }
  }

  public static String renderText(
      String template, Map<String, String> variables, String displayName, int maxLength) {
    if (template == null) {
      return null;
    }
    Matcher m = PLACEHOLDER_PATTERN.matcher(template);
    StringBuilder sb = new StringBuilder();
    while (m.find()) {
      String key = m.group(1);
      String replacement;
      if ("displayName".equals(key)) {
        replacement = (displayName == null || displayName.isBlank()) ? "bạn" : displayName.trim();
      } else if (variables != null && variables.containsKey(key) && variables.get(key) != null) {
        replacement = variables.get(key);
      } else {
        replacement = m.group(0);
      }
      m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
    }
    m.appendTail(sb);
    String rendered = sb.toString();
    if (rendered.length() > maxLength) {
      return rendered.substring(0, maxLength);
    }
    return rendered;
  }

  public static NormalizedAudience normalizeAudience(NotificationAudienceFilterRequest filter) {
    if (filter == null) {
      return new NormalizedAudience(Set.of(), Set.of(), Set.of());
    }
    Set<DevicePlatform> platforms =
        filter.platforms() == null
            ? Set.of()
            : filter.platforms().stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(TreeSet::new));
    Set<String> appVersions =
        filter.appVersions() == null
            ? Set.of()
            : filter.appVersions().stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .peek(
                    v -> {
                      if (v.length() > 20) {
                        throw new BusinessException(
                            ErrorCode.VALIDATION_ERROR,
                            Map.of("appVersions", "appVersion length must be at most 20"));
                      }
                    })
                .collect(Collectors.toCollection(TreeSet::new));
    Set<GoalType> goals =
        filter.goals() == null
            ? Set.of()
            : filter.goals().stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(TreeSet::new));
    return new NormalizedAudience(
        Collections.unmodifiableSet(platforms),
        Collections.unmodifiableSet(appVersions),
        Collections.unmodifiableSet(goals));
  }

  @SuppressWarnings("unchecked")
  public static NormalizedAudience fromAudienceMap(Map<String, Object> raw) {
    if (raw == null || raw.isEmpty()) {
      return new NormalizedAudience(Set.of(), Set.of(), Set.of());
    }
    Set<DevicePlatform> platforms = new TreeSet<>();
    if (raw.get("platforms") instanceof List<?> list) {
      for (Object item : list) {
        if (item != null) {
          platforms.add(DevicePlatform.valueOf(item.toString()));
        }
      }
    }
    Set<String> appVersions = new TreeSet<>();
    if (raw.get("appVersions") instanceof List<?> list) {
      for (Object item : list) {
        if (item != null && !item.toString().isBlank()) {
          appVersions.add(item.toString().trim());
        }
      }
    }
    Set<GoalType> goals = new TreeSet<>();
    if (raw.get("goals") instanceof List<?> list) {
      for (Object item : list) {
        if (item != null) {
          goals.add(GoalType.valueOf(item.toString()));
        }
      }
    }
    return new NormalizedAudience(
        Collections.unmodifiableSet(platforms),
        Collections.unmodifiableSet(appVersions),
        Collections.unmodifiableSet(goals));
  }

  public static Map<String, Object> toAudienceMap(NormalizedAudience audience) {
    Map<String, Object> map = new LinkedHashMap<>();
    map.put("scope", audience.isAll() ? "ALL" : "SEGMENT");
    map.put("platforms", audience.platforms().stream().map(Enum::name).toList());
    map.put("appVersions", List.copyOf(audience.appVersions()));
    map.put("goals", audience.goals().stream().map(Enum::name).toList());
    return map;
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

  public static <T> PageResponse<T> toPageResponse(Page<T> page) {
    return new PageResponse<>(
        page.getContent(),
        page.getNumber(),
        page.getSize(),
        page.getTotalElements(),
        page.getTotalPages());
  }

  public static String sha256(String input) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }

  public record NormalizedAudience(
      Set<DevicePlatform> platforms, Set<String> appVersions, Set<GoalType> goals) {
    public boolean isAll() {
      return platforms.isEmpty() && appVersions.isEmpty() && goals.isEmpty();
    }

    public boolean hasDeviceFilter() {
      return !platforms.isEmpty() || !appVersions.isEmpty();
    }
  }
}
