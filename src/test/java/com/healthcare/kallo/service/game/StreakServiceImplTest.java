package com.healthcare.kallo.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.healthcare.kallo.dto.response.game.StreakResponse;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.game.Streak;
import com.healthcare.kallo.model.game.StreakDayOverride;
import com.healthcare.kallo.model.game.StreakDayOverrideId;
import com.healthcare.kallo.model.game.enums.StreakOverrideKind;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.game.StreakDayOverrideRepository;
import com.healthcare.kallo.repository.game.StreakRepository;
import com.healthcare.kallo.service.game.impl.StreakServiceImpl;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static com.healthcare.kallo.config.GamePropertiesFixture.defaults;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StreakServiceImplTest {
  private static final UUID USER_ID = UUID.randomUUID();
  private static final LocalDate TODAY = LocalDate.of(2026, 11, 14);

  @Mock StreakRepository streaks;
  @Mock StreakDayOverrideRepository overrides;
  @Mock UserRepository users;
  @Mock DailyProgressProvider progress;
  @Mock BadgeService badges;
  @Mock LeaderboardChangeNotifier leaderboard;
  private StreakServiceImpl service;
  private User user;

  @BeforeEach
  void setUp() {
    user = new User();
    user.setId(USER_ID);
    user.setTimezone("Asia/Ho_Chi_Minh");
    when(users.findById(USER_ID)).thenReturn(Optional.of(user));
    var clock = Clock.fixed(Instant.parse("2026-11-13T17:00:00Z"), ZoneOffset.UTC);
    var resolver = new UserDayResolver(clock);
    var properties = defaults();
    var effectiveDates = new StreakEffectiveDates(progress, new DailyGoalPolicy(1, 10), overrides);
    service = new StreakServiceImpl(streaks, users, effectiveDates, resolver,
        properties, new StreakCalculator(), badges, leaderboard);
  }

  @Test
  void recomputeUsesConfiguredWindowAndPersistsCalculatedResult() {
    Streak existing = new Streak();
    existing.setUserId(USER_ID);
    existing.setLongestStreak(2);
    when(streaks.findByUserIdForUpdate(USER_ID)).thenReturn(Optional.of(existing));
    when(overrides.findInRange(eq(USER_ID), eq(TODAY.minusDays(399)), eq(TODAY)))
        .thenReturn(List.of());
    when(progress.findRange(eq(USER_ID), eq(TODAY.minusDays(399)), eq(TODAY)))
        .thenReturn(List.of(
            new DailyProgress(TODAY.minusDays(2), 2, 2_000, 2_000, 0, null, 0, null),
            new DailyProgress(TODAY.minusDays(1), 2, 2_000, 2_000, 0, null, 0, null),
            new DailyProgress(TODAY, 2, 2_000, 2_000, 0, null, 0, null)));

    service.recompute(USER_ID);

    var order = inOrder(streaks);
    order.verify(streaks).insertIfAbsent(USER_ID);
    order.verify(streaks).findByUserIdForUpdate(USER_ID);
    verify(streaks).upsert(USER_ID, 3, 3, TODAY);
    verify(badges).evaluate(eq(USER_ID), eq(java.util.Set.of(
        com.healthcare.kallo.model.game.enums.BadgeRuleType.STREAK_DAYS,
        com.healthcare.kallo.model.game.enums.BadgeRuleType.FIRST_LOG)));
  }

  @Test
  void getLazilyResetsStaleCurrentStreakWithoutWriting() {
    Streak stale = new Streak();
    stale.setUserId(USER_ID);
    stale.setCurrentStreak(7);
    stale.setLongestStreak(9);
    stale.setLastCompletedDate(TODAY.minusDays(2));
    when(streaks.findById(USER_ID)).thenReturn(Optional.of(stale));

    StreakResponse response = service.get(USER_ID);

    assertThat(response).isEqualTo(new StreakResponse(0, 9, TODAY.minusDays(2), false, false));
    verify(streaks, never()).upsert(any(), anyInt(), anyInt(), any());
  }

  @Test
  void getReportsYesterdayAsAtRiskAndMissingRowAsZero() {
    Streak atRisk = new Streak();
    atRisk.setUserId(USER_ID);
    atRisk.setCurrentStreak(3);
    atRisk.setLongestStreak(5);
    atRisk.setLastCompletedDate(TODAY.minusDays(1));
    when(streaks.findById(USER_ID)).thenReturn(Optional.of(atRisk));

    assertThat(service.get(USER_ID))
        .isEqualTo(new StreakResponse(3, 5, TODAY.minusDays(1), false, true));

    when(streaks.findById(USER_ID)).thenReturn(Optional.empty());
    assertThat(service.get(USER_ID)).isEqualTo(new StreakResponse(0, 0, null, false, false));
  }

  @Test
  void recomputeAppliesGrantAndRevokeOverridesAndResetLongestVariant() {
    Streak existing = new Streak();
    existing.setUserId(USER_ID);
    existing.setLongestStreak(10);
    when(streaks.findByUserIdForUpdate(USER_ID)).thenReturn(Optional.of(existing));

    StreakDayOverride grantYesterday = new StreakDayOverride();
    grantYesterday.setId(new StreakDayOverrideId(USER_ID, TODAY.minusDays(1)));
    grantYesterday.setKind(StreakOverrideKind.GRANT);
    StreakDayOverride revokeTwoDaysAgo = new StreakDayOverride();
    revokeTwoDaysAgo.setId(new StreakDayOverrideId(USER_ID, TODAY.minusDays(2)));
    revokeTwoDaysAgo.setKind(StreakOverrideKind.REVOKE);
    when(overrides.findInRange(eq(USER_ID), eq(TODAY.minusDays(399)), eq(TODAY)))
        .thenReturn(List.of(grantYesterday, revokeTwoDaysAgo));

    when(progress.findRange(eq(USER_ID), eq(TODAY.minusDays(399)), eq(TODAY)))
        .thenReturn(List.of(
            new DailyProgress(TODAY.minusDays(2), 2, 2_000, 2_000, 0, null, 0, null),
            new DailyProgress(TODAY, 2, 2_000, 2_000, 0, null, 0, null)));

    service.recompute(USER_ID, false);
    verify(streaks).upsert(USER_ID, 2, 10, TODAY);

    service.recompute(USER_ID, true);
    verify(streaks).upsert(USER_ID, 2, 2, TODAY);
  }

  @Test
  void recomputeCountsSingleLoggedMealTowardStreakRegardlessOfCalories() {
    Streak existing = new Streak();
    existing.setUserId(USER_ID);
    existing.setLongestStreak(0);
    when(streaks.findByUserIdForUpdate(USER_ID)).thenReturn(Optional.of(existing));
    when(overrides.findInRange(eq(USER_ID), eq(TODAY.minusDays(399)), eq(TODAY)))
        .thenReturn(List.of());
    when(progress.findRange(eq(USER_ID), eq(TODAY.minusDays(399)), eq(TODAY)))
        .thenReturn(List.of(
            new DailyProgress(TODAY, 1, 450, 2_180, 0, null, 0, null)));

    service.recompute(USER_ID);

    verify(streaks).upsert(USER_ID, 1, 1, TODAY);
  }
}
