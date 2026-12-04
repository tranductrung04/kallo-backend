package com.healthcare.kallo.service.game;

import static org.assertj.core.api.Assertions.assertThat;

import com.healthcare.kallo.model.game.Badge;
import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import com.healthcare.kallo.service.game.impl.ActiveMinutesTotalRule;
import com.healthcare.kallo.service.game.impl.CalorieGoalDaysRule;
import com.healthcare.kallo.service.game.impl.FirstLogRule;
import com.healthcare.kallo.service.game.impl.FriendsCountRule;
import com.healthcare.kallo.service.game.impl.MealPlansCreatedRule;
import com.healthcare.kallo.service.game.impl.MealsLoggedRule;
import com.healthcare.kallo.service.game.impl.StreakDaysRule;
import com.healthcare.kallo.service.game.impl.TotalPointsRule;
import com.healthcare.kallo.service.game.impl.WaterGoalDaysRule;
import com.healthcare.kallo.service.game.impl.WeightLogsCountRule;
import com.healthcare.kallo.service.game.impl.WorkoutsLoggedRule;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BadgeRuleTest {
  private static final UUID USER_ID = UUID.randomUUID();

  @Test
  void streakRuleUsesLongestStreakThreshold() {
    Badge badge = badge(BadgeRuleType.STREAK_DAYS, 7);
    var rule = new StreakDaysRule();

    assertThat(rule.isSatisfied(context(7, false, 0, 0, 0, 0, 0, 0, 0, 0, 0), badge)).isTrue();
    assertThat(rule.isSatisfied(context(6, false, 0, 0, 0, 0, 0, 0, 0, 0, 0), badge)).isFalse();
  }

  @Test
  void firstLogRuleRequiresLogAndPositiveThreshold() {
    Badge badge = badge(BadgeRuleType.FIRST_LOG, 1);
    var rule = new FirstLogRule();

    assertThat(rule.isSatisfied(context(0, true, 0, 0, 0, 0, 0, 0, 0, 0, 0), badge)).isTrue();
    assertThat(rule.isSatisfied(context(0, false, 0, 0, 0, 0, 0, 0, 0, 0, 0), badge)).isFalse();
    assertThat(rule.isSatisfied(context(0, true, 0, 0, 0, 0, 0, 0, 0, 0, 0), badge(BadgeRuleType.FIRST_LOG, 2))).isFalse();
    assertThat(rule.isSatisfied(context(0, true, 0, 0, 0, 0, 0, 0, 0, 0, 0), badge(BadgeRuleType.FIRST_LOG, null))).isFalse();
  }

  @Test
  void friendsRuleUsesAcceptedFriendCount() {
    Badge badge = badge(BadgeRuleType.FRIENDS_COUNT, 2);
    var rule = new FriendsCountRule();

    assertThat(rule.isSatisfied(context(0, false, 2, 0, 0, 0, 0, 0, 0, 0, 0), badge)).isTrue();
    assertThat(rule.isSatisfied(context(0, false, 1, 0, 0, 0, 0, 0, 0, 0, 0), badge)).isFalse();
  }

  @Test
  void expandedNumericRulesCheckThresholds() {
    assertThat(new MealsLoggedRule().isSatisfied(
        context(0, false, 0, 10, 0, 0, 0, 0, 0, 0, 0), badge(BadgeRuleType.MEALS_LOGGED, 10))).isTrue();
    assertThat(new MealsLoggedRule().isSatisfied(
        context(0, false, 0, 9, 0, 0, 0, 0, 0, 0, 0), badge(BadgeRuleType.MEALS_LOGGED, 10))).isFalse();

    assertThat(new WaterGoalDaysRule().isSatisfied(
        context(0, false, 0, 0, 7, 0, 0, 0, 0, 0, 0), badge(BadgeRuleType.WATER_GOAL_DAYS, 7))).isTrue();
    assertThat(new CalorieGoalDaysRule().isSatisfied(
        context(0, false, 0, 0, 0, 5, 0, 0, 0, 0, 0), badge(BadgeRuleType.CALORIE_GOAL_DAYS, 5))).isTrue();
    assertThat(new WorkoutsLoggedRule().isSatisfied(
        context(0, false, 0, 0, 0, 0, 3, 0, 0, 0, 0), badge(BadgeRuleType.WORKOUTS_LOGGED, 3))).isTrue();
    assertThat(new ActiveMinutesTotalRule().isSatisfied(
        context(0, false, 0, 0, 0, 0, 0, 150, 0, 0, 0), badge(BadgeRuleType.ACTIVE_MINUTES_TOTAL, 150))).isTrue();
    assertThat(new WeightLogsCountRule().isSatisfied(
        context(0, false, 0, 0, 0, 0, 0, 0, 4, 0, 0), badge(BadgeRuleType.WEIGHT_LOGS_COUNT, 4))).isTrue();
    assertThat(new TotalPointsRule().isSatisfied(
        context(0, false, 0, 0, 0, 0, 0, 0, 0, 500, 0), badge(BadgeRuleType.TOTAL_POINTS, 500))).isTrue();
    assertThat(new MealPlansCreatedRule().isSatisfied(
        context(0, false, 0, 0, 0, 0, 0, 0, 0, 0, 2), badge(BadgeRuleType.MEAL_PLANS_CREATED, 2))).isTrue();
  }

  private BadgeRuleContext context(
      int streak,
      boolean firstLog,
      long friends,
      long mealsLogged,
      long waterGoalDays,
      long calorieGoalDays,
      long workoutsLogged,
      long activeMinutesTotal,
      long weightLogsCount,
      long totalPoints,
      long mealPlansCreated) {
    return new BadgeRuleContext(
        USER_ID,
        streak,
        firstLog,
        friends,
        mealsLogged,
        waterGoalDays,
        calorieGoalDays,
        workoutsLogged,
        activeMinutesTotal,
        weightLogsCount,
        totalPoints,
        mealPlansCreated);
  }

  private Badge badge(BadgeRuleType type, Integer threshold) {
    Badge badge = new Badge();
    badge.setRuleType(type);
    badge.setThreshold(threshold);
    return badge;
  }
}
