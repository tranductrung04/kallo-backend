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
import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import com.healthcare.kallo.repository.game.BadgeRepository;
import com.healthcare.kallo.repository.game.UserBadgeRepository;
import com.healthcare.kallo.service.admin.AdminAuditService;
import com.healthcare.kallo.service.game.impl.AdminBadgeServiceImpl;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AdminBadgeServiceImplTest {
  private static final UUID ACTOR_ID = UUID.randomUUID();

  private BadgeRepository badges;
  private UserBadgeRepository userBadges;
  private AdminAuditService auditService;
  private AdminBadgeServiceImpl service;

  @BeforeEach
  void setUp() {
    badges = mock(BadgeRepository.class);
    userBadges = mock(UserBadgeRepository.class);
    auditService = mock(AdminAuditService.class);
    service = new AdminBadgeServiceImpl(badges, userBadges, auditService);
  }

  @Test
  void g4RejectsFirstLogWithThresholdOtherThanOne() {
    CreateBadgeRequest req =
        new CreateBadgeRequest(
            "First", "Desc", null, BadgeRuleType.FIRST_LOG, 5, 10, true, null);
    assertThatThrownBy(() -> service.create(ACTOR_ID, req, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);
  }

  @Test
  void g5AssignsAutoSortOrderAndRecordsAuditWithName() {
    CreateBadgeRequest req =
        new CreateBadgeRequest(
            "14d Streak", "Desc", null, BadgeRuleType.STREAK_DAYS, 14, 30, true, null);
    when(badges.findMaxSortOrder()).thenReturn(8);
    when(badges.saveAndFlush(any(Badge.class))).thenAnswer(inv -> {
      Badge b = inv.getArgument(0);
      b.setId(UUID.randomUUID());
      return b;
    });

    AdminBadgeResponse created = service.create(ACTOR_ID, req, "127.0.0.1");
    assertThat(created.sortOrder()).isEqualTo(9);
    verify(auditService)
        .record(
            any(),
            org.mockito.ArgumentMatchers.eq(AdminAction.BADGE_CREATED),
            org.mockito.ArgumentMatchers.eq("BADGE"),
            any(),
            org.mockito.ArgumentMatchers.eq("14d Streak"),
            any(),
            any(),
            any());
  }

  @Test
  void updateEnforcesOptimisticLockEarnedRuleLockAndNoopSkip() {
    UUID id = UUID.randomUUID();
    Badge existing = badge(id, "Streak 7", BadgeRuleType.STREAK_DAYS, 7, true, 2);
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
  void idempotentStatusSkipsAudit() {
    UUID id = UUID.randomUUID();
    Badge badge = badge(id, "Spring Cup", BadgeRuleType.STREAK_DAYS, 7, true, 1);
    when(badges.findById(id)).thenReturn(Optional.of(badge));

    AdminBadgeResponse alreadyActive =
        service.activate(
            ACTOR_ID, id, new AdminGameVersionedReasonRequest(1, "Already active"), "127.0.0.1");
    assertThat(alreadyActive.active()).isTrue();
    verify(auditService, never()).record(any(), any(), any(), any(), any(), any(), any(), any());
  }

  private static Badge badge(
      UUID id,
      String name,
      BadgeRuleType ruleType,
      Integer threshold,
      boolean active,
      int version) {
    Badge b = new Badge();
    b.setId(id);
    b.setName(name);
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
