package com.healthcare.kallo.service.game;

import com.healthcare.kallo.event.game.DailyProgressChangedEvent;
import com.healthcare.kallo.event.game.MealPlanCreatedEvent;
import com.healthcare.kallo.event.game.PointsChangedEvent;
import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class GameEventListener {
  private static final Logger log = LoggerFactory.getLogger(GameEventListener.class);
  private static final Set<BadgeRuleType> DAILY_PROGRESS_RULES = Set.of(
      BadgeRuleType.MEALS_LOGGED,
      BadgeRuleType.WATER_GOAL_DAYS,
      BadgeRuleType.CALORIE_GOAL_DAYS,
      BadgeRuleType.WORKOUTS_LOGGED,
      BadgeRuleType.ACTIVE_MINUTES_TOTAL,
      BadgeRuleType.WEIGHT_LOGS_COUNT);

  private final StreakService streaks;
  private final BadgeService badges;
  private final LeaderboardChangeNotifier leaderboard;

  public GameEventListener(
      StreakService streaks, BadgeService badges, LeaderboardChangeNotifier leaderboard) {
    this.streaks = streaks;
    this.badges = badges;
    this.leaderboard = leaderboard;
  }

  @Async("gameTaskExecutor")
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onDailyProgressChanged(DailyProgressChangedEvent event) {
    try {
      streaks.recompute(event.userId());
      badges.evaluate(event.userId(), DAILY_PROGRESS_RULES);
    } catch (RuntimeException exception) {
      log.warn("GAME streak/badge recompute failed for user {}", event.userId(), exception);
    }
    try {
      leaderboard.stepsChanged(event.userId(), event.localDate());
    } catch (RuntimeException exception) {
      log.warn("GAME steps leaderboard update failed for user {}", event.userId(), exception);
    }
  }

  @Async("gameTaskExecutor")
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onPointsChanged(PointsChangedEvent event) {
    try {
      badges.evaluate(event.userId(), Set.of(BadgeRuleType.TOTAL_POINTS));
    } catch (RuntimeException exception) {
      log.warn("GAME total-points badge evaluation failed for user {}", event.userId(), exception);
    }
  }

  @Async("gameTaskExecutor")
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onMealPlanCreated(MealPlanCreatedEvent event) {
    try {
      badges.evaluate(event.userId(), Set.of(BadgeRuleType.MEAL_PLANS_CREATED));
    } catch (RuntimeException exception) {
      log.warn("GAME meal-plan badge evaluation failed for user {}", event.userId(), exception);
    }
  }
}
