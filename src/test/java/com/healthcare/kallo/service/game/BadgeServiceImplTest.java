package com.healthcare.kallo.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.healthcare.kallo.config.GamePropertiesFixture;
import com.healthcare.kallo.dto.response.game.BadgeResponse;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.game.Badge;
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
import com.healthcare.kallo.service.game.impl.BadgeServiceImpl;
import com.healthcare.kallo.service.game.impl.StreakDaysRule;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class BadgeServiceImplTest {
  @Test
  void g6IncludesEarnedDeactivatedBadgeForEarnerButHidesFromNonEarner() {
    BadgeRepository badges = mock(BadgeRepository.class);
    UserBadgeRepository userBadges = mock(UserBadgeRepository.class);
    BadgeServiceImpl service =
        new BadgeServiceImpl(
            badges,
            userBadges,
            mock(PointService.class),
            mock(UserRepository.class),
            mock(StreakRepository.class),
            mock(FriendshipRepository.class),
            mock(UserFoodLogRepository.class),
            mock(DailySummaryRepository.class),
            mock(ActivityLogRepository.class),
            mock(WeightLogRepository.class),
            mock(PointTransactionRepository.class),
            mock(MealPlanRepository.class),
            mock(DailyProgressProvider.class),
            mock(UserDayResolver.class),
            GamePropertiesFixture.defaults(),
            mock(ApplicationEventPublisher.class),
            mock(GameAuditLogger.class),
            List.of(new StreakDaysRule()));

    Badge activeBadge = badge("FIRST_LOG", 1, true);
    Badge retiredEarnedBadge = badge("OLD_SEASON", 2, false);
    when(badges.findByActiveTrueOrderBySortOrderAscNameAsc()).thenReturn(List.of(activeBadge));

    UUID earnerId = UUID.randomUUID();
    UserBadge earned = new UserBadge();
    User user = new User();
    user.setId(earnerId);
    earned.setUser(user);
    earned.setBadge(retiredEarnedBadge);
    earned.setEarnedAt(Instant.parse("2026-10-01T00:00:00Z"));
    when(userBadges.findByUserId(earnerId)).thenReturn(List.of(earned));

    List<BadgeResponse> earnerList = service.list(earnerId);
    assertThat(earnerList).extracting(BadgeResponse::name).containsExactly("FIRST_LOG", "OLD_SEASON");
    assertThat(earnerList.get(0).ruleType()).isEqualTo(BadgeRuleType.STREAK_DAYS);
    assertThat(earnerList.get(0).threshold()).isEqualTo(7);
    assertThat(earnerList.get(1).earned()).isTrue();
    assertThat(earnerList.get(1).earnedAt()).isEqualTo(Instant.parse("2026-10-01T00:00:00Z"));

    UUID otherUserId = UUID.randomUUID();
    when(userBadges.findByUserId(otherUserId)).thenReturn(List.of());
    assertThat(service.list(otherUserId)).extracting(BadgeResponse::name).containsExactly("FIRST_LOG");
  }

  private static Badge badge(String name, int sortOrder, boolean active) {
    Badge b = new Badge();
    b.setId(UUID.randomUUID());
    b.setName(name);
    b.setDescription("Desc");
    b.setRuleType(BadgeRuleType.STREAK_DAYS);
    b.setThreshold(7);
    b.setPoints(10);
    b.setSortOrder(sortOrder);
    b.setActive(active);
    return b;
  }
}
