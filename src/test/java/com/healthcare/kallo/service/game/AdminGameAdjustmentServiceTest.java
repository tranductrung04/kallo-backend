package com.healthcare.kallo.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.config.GameProperties;
import com.healthcare.kallo.config.GamePropertiesFixture;
import com.healthcare.kallo.dto.request.game.AdjustPointsRequest;
import com.healthcare.kallo.dto.request.game.AdjustStreakRequest;
import com.healthcare.kallo.dto.request.game.PreviewStreakRequest;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.game.enums.StreakAdjustmentOp;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.game.BadgeRepository;
import com.healthcare.kallo.repository.game.GameAdjustmentRepository;
import com.healthcare.kallo.repository.game.PointTransactionRepository;
import com.healthcare.kallo.repository.game.StreakDayOverrideRepository;
import com.healthcare.kallo.repository.game.StreakRepository;
import com.healthcare.kallo.repository.game.UserBadgeRepository;
import com.healthcare.kallo.service.admin.AdminAuditService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AdminGameAdjustmentServiceTest {
  private static final UUID ACTOR_ID = UUID.randomUUID();
  private static final UUID USER_ID = UUID.randomUUID();
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-11-30T05:00:00Z"), ZoneOffset.UTC);

  private UserRepository users;
  private PointTransactionRepository pointTransactions;
  private PointService pointService;
  private StreakRepository streaks;
  private StreakDayOverrideRepository streakOverrides;
  private StreakEffectiveDates effectiveDates;
  private StreakService streakService;
  private UserBadgeRepository userBadges;
  private BadgeRepository badges;
  private GameAdjustmentRepository gameAdjustments;
  private AdminAuditService auditService;
  private EntityManager entityManager;

  @BeforeEach
  void setUp() {
    users = mock(UserRepository.class);
    pointTransactions = mock(PointTransactionRepository.class);
    pointService = mock(PointService.class);
    streaks = mock(StreakRepository.class);
    streakOverrides = mock(StreakDayOverrideRepository.class);
    effectiveDates = mock(StreakEffectiveDates.class);
    streakService = mock(StreakService.class);
    userBadges = mock(UserBadgeRepository.class);
    badges = mock(BadgeRepository.class);
    gameAdjustments = mock(GameAdjustmentRepository.class);
    auditService = mock(AdminAuditService.class);
    entityManager = mock(EntityManager.class);
    Query query = mock(Query.class);
    when(entityManager.createNativeQuery(any(String.class))).thenReturn(query);
    when(query.setParameter(any(String.class), any())).thenReturn(query);
    when(query.getSingleResult()).thenReturn(1);
  }

  private AdminGameAdjustmentService service(boolean enabled) {
    GameProperties base = GamePropertiesFixture.defaults();
    GameProperties props =
        new GameProperties(
            base.dailyGoal(),
            base.streak(),
            base.leaderboard(),
            base.friend(),
            base.search(),
            base.challenge(),
            base.ws(),
            new GameProperties.Admin(1000, enabled));
    return new AdminGameAdjustmentService(
        users,
        pointTransactions,
        pointService,
        streaks,
        streakOverrides,
        effectiveDates,
        new StreakCalculator(),
        streakService,
        userBadges,
        badges,
        gameAdjustments,
        auditService,
        new UserDayResolver(FIXED_CLOCK),
        props,
        FIXED_CLOCK,
        entityManager);
  }

  @Test
  void blocksAllPostEndpointsWhenDisabledAndBlocksSelfAdjustment() {
    AdminGameAdjustmentService disabled = service(false);
    assertThatThrownBy(
            () ->
                disabled.adjustPoints(
                    ACTOR_ID,
                    USER_ID,
                    new AdjustPointsRequest(UUID.randomUUID(), 10, "Reason test 123"),
                    "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.GAME_ADJUSTMENTS_DISABLED);

    assertThatThrownBy(
            () ->
                disabled.previewStreak(
                    ACTOR_ID,
                    USER_ID,
                    new PreviewStreakRequest(
                        StreakAdjustmentOp.GRANT_DAYS,
                        LocalDate.of(2026, 11, 29),
                        LocalDate.of(2026, 11, 30),
                        false)))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.GAME_ADJUSTMENTS_DISABLED);

    AdminGameAdjustmentService enabled = service(true);
    assertThatThrownBy(
            () ->
                enabled.adjustPoints(
                    ACTOR_ID,
                    ACTOR_ID,
                    new AdjustPointsRequest(UUID.randomUUID(), 10, "Self test 123"),
                    "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.SELF_ADJUSTMENT_NOT_ALLOWED);

    assertThatThrownBy(
            () ->
                enabled.adjustStreak(
                    ACTOR_ID,
                    ACTOR_ID,
                    new AdjustStreakRequest(
                        UUID.randomUUID(),
                        StreakAdjustmentOp.GRANT_DAYS,
                        LocalDate.of(2026, 11, 29),
                        LocalDate.of(2026, 11, 30),
                        false,
                        "Self streak test"),
                    "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.SELF_ADJUSTMENT_NOT_ALLOWED);
  }

  @Test
  void validatesPointsDeltaAndReasonAndStreakDateBounds() {
    AdminGameAdjustmentService svc = service(true);
    User user = new User();
    user.setId(USER_ID);
    user.setTimezone("Asia/Ho_Chi_Minh");
    user.setCreatedAt(Instant.parse("2026-11-20T00:00:00Z"));
    when(users.findById(USER_ID)).thenReturn(Optional.of(user));

    assertThatThrownBy(
            () ->
                svc.adjustPoints(
                    ACTOR_ID,
                    USER_ID,
                    new AdjustPointsRequest(UUID.randomUUID(), 1001, "Too high points"),
                    "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);

    assertThatThrownBy(
            () ->
                svc.adjustPoints(
                    ACTOR_ID,
                    USER_ID,
                    new AdjustPointsRequest(UUID.randomUUID(), 10, "aaaaa"),
                    "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);

    // Future date in user's timezone (today is 2026-11-30)
    assertThatThrownBy(
            () ->
                svc.previewStreak(
                    ACTOR_ID,
                    USER_ID,
                    new PreviewStreakRequest(
                        StreakAdjustmentOp.GRANT_DAYS,
                        LocalDate.of(2026, 11, 30),
                        LocalDate.of(2026, 12, 1),
                        false)))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);

    // Before user creation date
    assertThatThrownBy(
            () ->
                svc.previewStreak(
                    ACTOR_ID,
                    USER_ID,
                    new PreviewStreakRequest(
                        StreakAdjustmentOp.GRANT_DAYS,
                        LocalDate.of(2026, 11, 19),
                        LocalDate.of(2026, 11, 20),
                        false)))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);

    // resetLongest invalid with GRANT_DAYS
    assertThatThrownBy(
            () ->
                svc.previewStreak(
                    ACTOR_ID,
                    USER_ID,
                    new PreviewStreakRequest(
                        StreakAdjustmentOp.GRANT_DAYS,
                        LocalDate.of(2026, 11, 28),
                        LocalDate.of(2026, 11, 29),
                        true)))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);

    // from > to -> INVALID_TIME_RANGE
    assertThatThrownBy(
            () ->
                svc.previewStreak(
                    ACTOR_ID,
                    USER_ID,
                    new PreviewStreakRequest(
                        StreakAdjustmentOp.GRANT_DAYS,
                        LocalDate.of(2026, 11, 29),
                        LocalDate.of(2026, 11, 28),
                        false)))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.INVALID_TIME_RANGE);

    // > 31 days
    user.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
    assertThatThrownBy(
            () ->
                svc.previewStreak(
                    ACTOR_ID,
                    USER_ID,
                    new PreviewStreakRequest(
                        StreakAdjustmentOp.GRANT_DAYS,
                        LocalDate.of(2026, 10, 29),
                        LocalDate.of(2026, 11, 30),
                        false)))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);

    verify(pointService, org.mockito.Mockito.never()).adjust(any(), any(), org.mockito.ArgumentMatchers.anyInt());
  }
}
