package com.healthcare.kallo.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.dto.request.game.AdminGameVersionedReasonRequest;
import com.healthcare.kallo.dto.request.game.CreateBadgeRequest;
import com.healthcare.kallo.dto.request.game.UpdateBadgeRequest;
import com.healthcare.kallo.dto.response.game.AdminBadgeResponse;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.game.Badge;
import com.healthcare.kallo.model.game.Challenge;
import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import com.healthcare.kallo.repository.game.BadgeRepository;
import com.healthcare.kallo.repository.game.ChallengeRepository;
import com.healthcare.kallo.repository.game.UserBadgeRepository;
import com.healthcare.kallo.service.admin.AdminAuditService;
import com.healthcare.kallo.service.game.impl.AdminBadgeServiceImpl;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AdminBadgeServiceImplTest {
  private static final UUID ACTOR_ID = UUID.randomUUID();
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-11-30T05:00:00Z"), ZoneOffset.UTC);

  private BadgeRepository badges;
  private UserBadgeRepository userBadges;
  private ChallengeRepository challenges;
  private AdminAuditService auditService;
  private AdminBadgeServiceImpl service;

  @BeforeEach
  void setUp() {
    badges = mock(BadgeRepository.class);
    userBadges = mock(UserBadgeRepository.class);
    challenges = mock(ChallengeRepository.class);
    auditService = mock(AdminAuditService.class);
    service = new AdminBadgeServiceImpl(badges, userBadges, challenges, auditService, FIXED_CLOCK);
  }

  @Test
  void g4RejectsFirstLogWithThresholdOtherThanOne() {
    CreateBadgeRequest req =
        new CreateBadgeRequest(
            "FIRST_LOG_5", "First", "Desc", null, BadgeRuleType.FIRST_LOG, 5, 10, true, null);
    assertThatThrownBy(() -> service.create(ACTOR_ID, req, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);
  }

  @Test
  void g3BlocksCreatingOrActivatingUnsupportedWeightGoalReachedBadge() {
    CreateBadgeRequest activeReq =
        new CreateBadgeRequest(
            "GOAL_ACTIVE", "Goal", "Desc", null, BadgeRuleType.WEIGHT_GOAL_REACHED, null, 50, true, 10);
    assertThatThrownBy(() -> service.create(ACTOR_ID, activeReq, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.BADGE_RULE_NOT_SUPPORTED);

    UUID id = UUID.randomUUID();
    Badge inactive = badge(id, "GOAL_INACTIVE", BadgeRuleType.WEIGHT_GOAL_REACHED, null, false, 0);
    when(badges.findById(id)).thenReturn(Optional.of(inactive));

    assertThatThrownBy(
            () ->
                service.activate(
                    ACTOR_ID,
                    id,
                    new AdminGameVersionedReasonRequest(0, "Try enabling unsupported badge"),
                    "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.BADGE_RULE_NOT_SUPPORTED);
  }

  @Test
  void g5RejectsDuplicateCodeAndAssignsAutoSortOrder() {
    when(badges.existsByCode("STREAK_14")).thenReturn(true);
    CreateBadgeRequest dup =
        new CreateBadgeRequest(
            "STREAK_14", "14d", "Desc", null, BadgeRuleType.STREAK_DAYS, 14, 30, true, null);
    assertThatThrownBy(() -> service.create(ACTOR_ID, dup, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.BADGE_CODE_EXISTS);

    when(badges.existsByCode("STREAK_14")).thenReturn(false);
    when(badges.findMaxSortOrder()).thenReturn(8);
    when(badges.saveAndFlush(any(Badge.class))).thenAnswer(inv -> {
      Badge b = inv.getArgument(0);
      b.setId(UUID.randomUUID());
      return b;
    });

    AdminBadgeResponse created = service.create(ACTOR_ID, dup, "127.0.0.1");
    assertThat(created.sortOrder()).isEqualTo(9);
    verify(auditService)
        .record(
            any(),
            org.mockito.ArgumentMatchers.eq(AdminAction.BADGE_CREATED),
            org.mockito.ArgumentMatchers.eq("BADGE"),
            any(),
            org.mockito.ArgumentMatchers.eq("STREAK_14"),
            any(),
            any(),
            any());
  }

  @Test
  void updateEnforcesOptimisticLockEarnedRuleLockAndNoopSkip() {
    UUID id = UUID.randomUUID();
    Badge existing = badge(id, "STREAK_7", BadgeRuleType.STREAK_DAYS, 7, true, 2);
    when(badges.findById(id)).thenReturn(Optional.of(existing));

    UpdateBadgeRequest stale =
        new UpdateBadgeRequest(
            1, "Streak 7", "Desc", "icon", BadgeRuleType.STREAK_DAYS, 7, 20, true, 2, null);
    assertThatThrownBy(() -> service.update(ACTOR_ID, id, stale, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VERSION_CONFLICT);

    when(userBadges.countByBadgeId(id)).thenReturn(3L);
    UpdateBadgeRequest changeRule =
        new UpdateBadgeRequest(
            2, "Streak 7", "Desc", "icon", BadgeRuleType.STREAK_DAYS, 10, 20, true, 2, "Change threshold");
    assertThatThrownBy(() -> service.update(ACTOR_ID, id, changeRule, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.BADGE_LOCKED);

    UpdateBadgeRequest noop =
        new UpdateBadgeRequest(
            2, "Streak 7", "Desc", "icon", BadgeRuleType.STREAK_DAYS, 7, 20, true, 2, null);
    AdminBadgeResponse res = service.update(ACTOR_ID, id, noop, "127.0.0.1");
    assertThat(res.locked()).isTrue();
    verify(badges, never()).saveAndFlush(any());
    verify(auditService, never()).record(any(), any(), any(), any(), any(), any(), any(), any());
  }

  @Test
  void g7BlocksDeactivatingBadgeLinkedToActiveChallengeAndIdempotentStatusSkipsAudit() {
    UUID id = UUID.randomUUID();
    Badge badge = badge(id, "SPRING_CUP", BadgeRuleType.CHALLENGE, null, true, 1);
    when(badges.findById(id)).thenReturn(Optional.of(badge));

    AdminBadgeResponse alreadyActive =
        service.activate(
            ACTOR_ID, id, new AdminGameVersionedReasonRequest(1, "Already active"), "127.0.0.1");
    assertThat(alreadyActive.active()).isTrue();
    verify(auditService, never()).record(any(), any(), any(), any(), any(), any(), any(), any());

    Challenge activeChallenge = new Challenge();
    activeChallenge.setId(UUID.randomUUID());
    activeChallenge.setTitle("Spring Challenge");
    when(challenges.findActiveLinkedToBadge(any(), any())).thenReturn(List.of(activeChallenge));

    assertThatThrownBy(
            () ->
                service.deactivate(
                    ACTOR_ID,
                    id,
                    new AdminGameVersionedReasonRequest(1, "Disable linked badge"),
                    "127.0.0.1"))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.BADGE_LINKED_TO_ACTIVE_CHALLENGE);
              assertThat(ex.getDetails()).isNotNull();
            });
  }

  private static Badge badge(
      UUID id,
      String code,
      BadgeRuleType ruleType,
      Integer threshold,
      boolean active,
      int version) {
    Badge b = new Badge();
    b.setId(id);
    b.setCode(code);
    b.setName("Streak 7");
    b.setDescription("Desc");
    b.setIconKey("icon");
    b.setRuleType(ruleType);
    b.setThreshold(threshold);
    b.setPoints(20);
    b.setActive(active);
    b.setSortOrder(2);
    b.setVersion(version);
    return b;
  }
}
