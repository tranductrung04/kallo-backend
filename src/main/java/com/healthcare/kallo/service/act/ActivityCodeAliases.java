package com.healthcare.kallo.service.act;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Single source of truth for legacy activity type aliases and protected core target codes. */
public final class ActivityCodeAliases {

  private static final Map<String, String> ALIAS_TO_TARGET;
  private static final Set<String> CORE_CODES;
  private static final Map<String, List<String>> TARGET_TO_ALIASES;

  static {
    Map<String, String> map = new LinkedHashMap<>();
    map.put("walking", "WALK_BRISK");
    map.put("running", "RUN_8KMH");
    map.put("cycling", "CYCLING_MODERATE");
    map.put("swimming", "SWIM_GENERAL");
    map.put("gym", "WEIGHT_TRAINING");
    map.put("yoga", "YOGA_HATHA");
    map.put("badminton", "BADMINTON");
    map.put("pickleball", "PICKLEBALL");
    map.put("football", "SOCCER");
    map.put("jump_rope", "JUMP_ROPE");
    map.put("other", "GENERAL_WORKOUT");
    map.put("d_walking", "WALK_BRISK");
    map.put("d_cycling", "CYCLING_MODERATE");
    map.put("d_hiking", "HIKING");
    map.put("b_soccer", "SOCCER");
    map.put("b_basketball", "BASKETBALL");
    map.put("b_table_tennis", "TABLE_TENNIS");
    map.put("b_swimming", "SWIM_GENERAL");
    map.put("c_badminton", "BADMINTON");
    map.put("c_running", "RUNNING_FAST");
    map.put("c_jogging", "JOGGING");
    map.put("n_jump_rope", "JUMP_ROPE");
    map.put("p_pickleball", "PICKLEBALL");
    map.put("t_weight_training", "WEIGHT_TRAINING");
    map.put("y_yoga", "YOGA_HATHA");

    ALIAS_TO_TARGET = Collections.unmodifiableMap(map);
    CORE_CODES = Set.copyOf(map.values());

    Map<String, Set<String>> reverse = new LinkedHashMap<>();
    for (Map.Entry<String, String> entry : map.entrySet()) {
      reverse.computeIfAbsent(entry.getValue(), k -> new TreeSet<>()).add(entry.getKey());
    }
    Map<String, List<String>> frozenReverse = new LinkedHashMap<>();
    reverse.forEach((target, aliases) -> frozenReverse.put(target, List.copyOf(aliases)));
    TARGET_TO_ALIASES = Collections.unmodifiableMap(frozenReverse);
  }

  private ActivityCodeAliases() {}

  public static String normalizeCode(String code) {
    if (code == null) {
      return "";
    }
    String lower = code.toLowerCase(Locale.ROOT);
    String mapped = ALIAS_TO_TARGET.get(lower);
    if (mapped != null) {
      return mapped;
    }
    return code.replaceFirst("^[a-zA-Z]_", "").toUpperCase(Locale.ROOT);
  }

  public static boolean isCoreCode(String code) {
    return code != null && CORE_CODES.contains(code);
  }

  public static Set<String> coreCodes() {
    return CORE_CODES;
  }

  public static Map<String, String> allAliases() {
    return ALIAS_TO_TARGET;
  }

  public static boolean isAliasKey(String code) {
    return code != null && ALIAS_TO_TARGET.containsKey(code.toLowerCase(Locale.ROOT));
  }

  public static List<String> aliasesFor(String targetCode) {
    return TARGET_TO_ALIASES.getOrDefault(targetCode, List.of());
  }
}
