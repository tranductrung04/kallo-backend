package com.healthcare.kallo.service.game;

import com.healthcare.kallo.model.game.StreakDayOverride;
import com.healthcare.kallo.model.game.enums.StreakOverrideKind;
import com.healthcare.kallo.repository.game.StreakDayOverrideRepository;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Builds effective streak completion dates by combining natural daily progress and admin overrides. */
@Component
public class StreakEffectiveDates {
  private final DailyProgressProvider progress;
  private final DailyGoalPolicy goalPolicy;
  private final StreakDayOverrideRepository overrides;

  public StreakEffectiveDates(
      DailyProgressProvider progress,
      DailyGoalPolicy goalPolicy,
      StreakDayOverrideRepository overrides) {
    this.progress = progress;
    this.goalPolicy = goalPolicy;
    this.overrides = overrides;
  }

  public Set<LocalDate> natural(UUID userId, LocalDate from, LocalDate today) {
    Set<LocalDate> metDates = new HashSet<>();
    List<DailyProgress> dailyProgress = progress.findRange(userId, from, today);
    if (dailyProgress == null) {
      return metDates;
    }
    for (DailyProgress daily : dailyProgress) {
      if (daily != null
          && daily.localDate() != null
          && !daily.localDate().isBefore(from)
          && !daily.localDate().isAfter(today)
          && goalPolicy.isStreakMet(daily)) {
        metDates.add(daily.localDate());
      }
    }
    return metDates;
  }

  public Set<LocalDate> compute(UUID userId, LocalDate from, LocalDate today) {
    Set<LocalDate> base = natural(userId, from, today);
    List<StreakDayOverride> activeOverrides = overrides.findInRange(userId, from, today);
    return applyOverrides(base, activeOverrides);
  }

  public Set<LocalDate> applyOverrides(Set<LocalDate> naturalDates, List<StreakDayOverride> activeOverrides) {
    Set<LocalDate> effective = new HashSet<>(naturalDates);
    if (activeOverrides == null) {
      return effective;
    }
    for (StreakDayOverride override : activeOverrides) {
      if (override.getId() == null || override.getId().getLocalDate() == null) {
        continue;
      }
      if (override.getKind() == StreakOverrideKind.GRANT) {
        effective.add(override.getId().getLocalDate());
      } else if (override.getKind() == StreakOverrideKind.REVOKE) {
        effective.remove(override.getId().getLocalDate());
      }
    }
    return effective;
  }
}
