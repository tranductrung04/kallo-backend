package com.healthcare.kallo.service.game.impl;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.config.GameProperties;
import com.healthcare.kallo.dto.response.game.BadgeResponse;
import com.healthcare.kallo.event.game.BadgeEarnedEvent;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.game.Badge;
import com.healthcare.kallo.model.game.Streak;
import com.healthcare.kallo.model.game.UserBadge;
import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import com.healthcare.kallo.repository.act.ActivityLogRepository;
import com.healthcare.kallo.repository.act.WeightLogRepository;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.game.BadgeRepository;
import com.healthcare.kallo.repository.game.FriendshipRepository;
import com.healthcare.kallo.repository.game.PointTransactionRepository;
import com.healthcare.kallo.repository.game.StreakRepository;
import com.healthcare.kallo.repository.game.UserBadgeRepository;
import com.healthcare.kallo.repository.nutri.DailySummaryRepository;
import com.healthcare.kallo.repository.nutri.UserFoodLogRepository;
import com.healthcare.kallo.repository.plan.MealPlanRepository;
import com.healthcare.kallo.service.game.BadgeRule;
import com.healthcare.kallo.service.game.BadgeRuleContext;
import com.healthcare.kallo.service.game.BadgeService;
import com.healthcare.kallo.service.game.DailyProgressProvider;
import com.healthcare.kallo.service.game.GameAuditLogger;
import com.healthcare.kallo.service.game.PointService;
import com.healthcare.kallo.service.game.UserDayResolver;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BadgeServiceImpl implements BadgeService {
  private final BadgeRepository badges;
  private final UserBadgeRepository userBadges;
  private final PointService points;
  private final UserRepository users;
  private final StreakRepository streaks;
  private final FriendshipRepository friendships;
  private final UserFoodLogRepository foodLogs;
  private final DailySummaryRepository dailySummaries;
  private final ActivityLogRepository activityLogs;
  private final WeightLogRepository weightLogs;
  private final PointTransactionRepository pointTransactions;
  private final MealPlanRepository mealPlans;
  private final DailyProgressProvider progress;
  private final UserDayResolver days;
  private final GameProperties properties;
  private final ApplicationEventPublisher events;
  private final GameAuditLogger audit;
  private final Map<BadgeRuleType, BadgeRule> rules;

  public BadgeServiceImpl(
      BadgeRepository badges,
      UserBadgeRepository userBadges,
      PointService points,
      UserRepository users,
      StreakRepository streaks,
      FriendshipRepository friendships,
      UserFoodLogRepository foodLogs,
      DailySummaryRepository dailySummaries,
      ActivityLogRepository activityLogs,
      WeightLogRepository weightLogs,
      PointTransactionRepository pointTransactions,
      MealPlanRepository mealPlans,
      DailyProgressProvider progress,
      UserDayResolver days,
      GameProperties properties,
      ApplicationEventPublisher events,
      GameAuditLogger audit,
      List<BadgeRule> rules) {
    this.badges = badges;
    this.userBadges = userBadges;
    this.points = points;
    this.users = users;
    this.streaks = streaks;
    this.friendships = friendships;
    this.foodLogs = foodLogs;
    this.dailySummaries = dailySummaries;
    this.activityLogs = activityLogs;
    this.weightLogs = weightLogs;
    this.pointTransactions = pointTransactions;
    this.mealPlans = mealPlans;
    this.progress = progress;
    this.days = days;
    this.properties = properties;
    this.events = events;
    this.audit = audit;
    this.rules = rules.stream().collect(Collectors.toUnmodifiableMap(BadgeRule::type, Function.identity()));
  }

  @Override
  @Transactional(readOnly = true)
  public List<BadgeResponse> list(UUID userId) {
    List<Badge> available = badges.findByActiveTrueOrderBySortOrderAscNameAsc();
    List<UserBadge> userEarned = userBadges.findByUserId(userId);
    Map<UUID, UserBadge> earned = userEarned.stream()
        .collect(Collectors.toMap(value -> value.getBadge().getId(), Function.identity()));
    Map<UUID, Badge> merged = new LinkedHashMap<>();
    for (Badge badge : available) {
      merged.put(badge.getId(), badge);
    }
    for (UserBadge ub : userEarned) {
      merged.putIfAbsent(ub.getBadge().getId(), ub.getBadge());
    }
    return merged.values().stream()
        .sorted(Comparator.comparingInt(Badge::getSortOrder).thenComparing(Badge::getName))
        .map(badge -> {
          UserBadge userBadge = earned.get(badge.getId());
          return new BadgeResponse(
              badge.getId(),
              badge.getName(),
              badge.getDescription(),
              badge.getRuleType(),
              badge.getThreshold(),
              badge.getPoints(),
              userBadge != null,
              userBadge == null ? null : userBadge.getEarnedAt());
        }).toList();
  }

  @Override
  @Transactional
  public void evaluate(UUID userId, Collection<BadgeRuleType> triggers) {
    if (triggers == null || triggers.isEmpty()) return;
    List<BadgeRuleType> types = triggers.stream().distinct().toList();
    List<Badge> candidates = badges.findActiveByRuleTypeIn(types, userId);
    if (candidates.isEmpty()) return;
    Set<BadgeRuleType> needed = candidates.stream().map(Badge::getRuleType).collect(Collectors.toSet());
    BadgeRuleContext context = context(userId, needed);
    for (Badge badge : candidates) {
      BadgeRule rule = rules.get(badge.getRuleType());
      if (rule != null && rule.isSatisfied(context, badge)) grantNew(userId, badge);
    }
  }

  @Override
  @Transactional
  public boolean grant(UUID userId, UUID badgeId) {
    Badge badge = badges.findById(badgeId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    if (!badge.isActive()) return false;
    return grantNew(userId, badge);
  }

  private boolean grantNew(UUID userId, Badge badge) {
    if (userBadges.insertIfAbsent(userId, badge.getId()) != 1) return false;
    points.award(userId, com.healthcare.kallo.model.game.enums.PointSource.BADGE,
        badge.getId(), badge.getPoints());
    events.publishEvent(new BadgeEarnedEvent(userId, badge.getId(), badge.getPoints()));
    audit.badge("badge_earned", userId, badge.getId());
    return true;
  }

  private BadgeRuleContext context(UUID userId, Set<BadgeRuleType> needed) {
    int longestStreak = 0;
    if (needed.contains(BadgeRuleType.STREAK_DAYS)) {
      Streak streak = streaks.findById(userId).orElse(null);
      longestStreak = streak == null ? 0 : streak.getLongestStreak();
    }
    boolean firstLog = false;
    if (needed.contains(BadgeRuleType.FIRST_LOG)) {
      firstLog = progress.findRange(userId, startDate(userId), today(userId)).stream()
          .anyMatch(value -> value != null && value.mealsLogged() > 0);
    }
    long friendsCount = needed.contains(BadgeRuleType.FRIENDS_COUNT)
        ? friendships.countAcceptedByUserId(userId) : 0L;
    long mealsLogged = needed.contains(BadgeRuleType.MEALS_LOGGED)
        ? foodLogs.countByUserIdAndDeletedAtIsNull(userId) : 0L;
    long waterGoalDays = needed.contains(BadgeRuleType.WATER_GOAL_DAYS)
        ? dailySummaries.countWaterGoalDays(userId) : 0L;
    long calorieGoalDays = needed.contains(BadgeRuleType.CALORIE_GOAL_DAYS)
        ? dailySummaries.countByUserIdAndIsGoalAchievedTrue(userId) : 0L;
    long workoutsLogged = needed.contains(BadgeRuleType.WORKOUTS_LOGGED)
        ? activityLogs.countByUserIdAndDeletedAtIsNullAndSupersededByIsNull(userId) : 0L;
    long activeMinutesTotal = needed.contains(BadgeRuleType.ACTIVE_MINUTES_TOTAL)
        ? activityLogs.sumActiveMinutesByUserId(userId) : 0L;
    long weightLogsCount = needed.contains(BadgeRuleType.WEIGHT_LOGS_COUNT)
        ? weightLogs.countByUserIdAndDeletedAtIsNull(userId) : 0L;
    long totalPoints = needed.contains(BadgeRuleType.TOTAL_POINTS)
        ? pointTransactions.sumAllByUser(userId) : 0L;
    long mealPlansCreated = needed.contains(BadgeRuleType.MEAL_PLANS_CREATED)
        ? mealPlans.countByUserId(userId) : 0L;
    return new BadgeRuleContext(
        userId,
        longestStreak,
        firstLog,
        friendsCount,
        mealsLogged,
        waterGoalDays,
        calorieGoalDays,
        workoutsLogged,
        activeMinutesTotal,
        weightLogsCount,
        totalPoints,
        mealPlansCreated);
  }

  private User user(UUID userId) {
    return users.findById(userId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
  }

  private LocalDate startDate(UUID userId) {
    return today(userId).minusDays(properties.streak().windowDays() - 1L);
  }

  private LocalDate today(UUID userId) {
    return days.today(user(userId));
  }
}
