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
import com.healthcare.kallo.dto.request.game.CreateChallengeRequest;
import com.healthcare.kallo.dto.request.game.UpdateChallengeRequest;
import com.healthcare.kallo.model.game.Challenge;
import com.healthcare.kallo.model.game.enums.ChallengeMetric;
import com.healthcare.kallo.repository.game.BadgeRepository;
import com.healthcare.kallo.repository.game.ChallengeRepository;
import com.healthcare.kallo.repository.game.UserChallengeRepository;
import com.healthcare.kallo.service.admin.AdminAuditService;
import com.healthcare.kallo.service.game.impl.AdminChallengeServiceImpl;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AdminChallengeServiceImplTest {
  private static final UUID ACTOR_ID = UUID.randomUUID();
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-11-15T05:00:00Z"), ZoneOffset.UTC);

  @Test
  void rejectsMetricChangeAfterParticipationWithConflict() {
    ChallengeRepository challenges = mock(ChallengeRepository.class);
    BadgeRepository badges = mock(BadgeRepository.class);
    UserChallengeRepository participations = mock(UserChallengeRepository.class);
    AdminAuditService auditService = mock(AdminAuditService.class);
    UUID challengeId = UUID.randomUUID();
    Challenge challenge = new Challenge();
    challenge.setId(challengeId);
    challenge.setMetric(ChallengeMetric.LOG_DAYS);
    challenge.setTargetValue(3);
    challenge.setVersion(0);
    when(challenges.findById(challengeId)).thenReturn(Optional.of(challenge));
    when(participations.countByChallengeId(challengeId)).thenReturn(1L);

    UpdateChallengeRequest request = new UpdateChallengeRequest(
        0, "Challenge", "Description", ChallengeMetric.STEPS_TOTAL, 3,
        LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), 10, null, true, "Change metric");

    assertThatThrownBy(() -> new AdminChallengeServiceImpl(
        challenges, badges, participations, auditService, FIXED_CLOCK)
        .update(ACTOR_ID, challengeId, request, "127.0.0.1"))
        .isInstanceOfSatisfying(BusinessException.class,
            error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.CHALLENGE_LOCKED));
  }

  @Test
  void rejectsEndDateBeforeStartDate() {
    ChallengeRepository challenges = mock(ChallengeRepository.class);
    BadgeRepository badges = mock(BadgeRepository.class);
    UserChallengeRepository participations = mock(UserChallengeRepository.class);
    AdminAuditService auditService = mock(AdminAuditService.class);
    CreateChallengeRequest request = new CreateChallengeRequest(
        "Challenge", "Description", ChallengeMetric.LOG_DAYS, 3,
        LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 1), 10, null, true);

    assertThatThrownBy(() -> new AdminChallengeServiceImpl(
        challenges, badges, participations, auditService, FIXED_CLOCK)
        .create(ACTOR_ID, request, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.INVALID_PARAMETER);
  }

  @Test
  void rejectsTargetDaysExceedingDurationAndPastEndDateOnCreate() {
    ChallengeRepository challenges = mock(ChallengeRepository.class);
    BadgeRepository badges = mock(BadgeRepository.class);
    UserChallengeRepository participations = mock(UserChallengeRepository.class);
    AdminAuditService auditService = mock(AdminAuditService.class);
    AdminChallengeServiceImpl service =
        new AdminChallengeServiceImpl(challenges, badges, participations, auditService, FIXED_CLOCK);

    CreateChallengeRequest tooHard = new CreateChallengeRequest(
        "Challenge", "Description", ChallengeMetric.WATER_GOAL_DAYS, 10,
        LocalDate.of(2026, 11, 15), LocalDate.of(2026, 11, 20), 10, null, true);
    assertThatThrownBy(() -> service.create(ACTOR_ID, tooHard, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);

    CreateChallengeRequest pastEnd = new CreateChallengeRequest(
        "Challenge", "Description", ChallengeMetric.WATER_GOAL_DAYS, 3,
        LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 10), 10, null, true);
    assertThatThrownBy(() -> service.create(ACTOR_ID, pastEnd, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);
  }

  @Test
  void rejectsDateLockConflictsWhenParticipantsExist() {
    ChallengeRepository challenges = mock(ChallengeRepository.class);
    BadgeRepository badges = mock(BadgeRepository.class);
    UserChallengeRepository participations = mock(UserChallengeRepository.class);
    AdminAuditService auditService = mock(AdminAuditService.class);
    UUID challengeId = UUID.randomUUID();
    Challenge challenge = new Challenge();
    challenge.setId(challengeId);
    challenge.setTitle("Water");
    challenge.setDescription("Drink");
    challenge.setMetric(ChallengeMetric.WATER_GOAL_DAYS);
    challenge.setTargetValue(3);
    challenge.setStartDate(LocalDate.of(2026, 11, 1));
    challenge.setEndDate(LocalDate.of(2026, 11, 30));
    challenge.setPointsReward(20);
    challenge.setActive(true);
    challenge.setVersion(1);
    when(challenges.findById(challengeId)).thenReturn(Optional.of(challenge));
    when(participations.countByChallengeId(challengeId)).thenReturn(2L);
    when(participations.findEarliestJoinedLocalDate(challengeId))
        .thenReturn(Optional.of(LocalDate.of(2026, 11, 5)));

    AdminChallengeServiceImpl service =
        new AdminChallengeServiceImpl(challenges, badges, participations, auditService, FIXED_CLOCK);

    UpdateChallengeRequest moveStartPastJoin = new UpdateChallengeRequest(
        1, "Water", "Drink", ChallengeMetric.WATER_GOAL_DAYS, 3,
        LocalDate.of(2026, 11, 6), LocalDate.of(2026, 11, 30), 20, null, true, "Shift start");
    assertThatThrownBy(() -> service.update(ACTOR_ID, challengeId, moveStartPastJoin, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.CHALLENGE_DATES_LOCKED);

    UpdateChallengeRequest shortenBeforeToday = new UpdateChallengeRequest(
        1, "Water", "Drink", ChallengeMetric.WATER_GOAL_DAYS, 3,
        LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 14), 20, null, true, "End early");
    assertThatThrownBy(() -> service.update(ACTOR_ID, challengeId, shortenBeforeToday, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.CHALLENGE_DATES_LOCKED);

    UpdateChallengeRequest noop = new UpdateChallengeRequest(
        1, "Water", "Drink", ChallengeMetric.WATER_GOAL_DAYS, 3,
        LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), 20, null, true, null);
    service.update(ACTOR_ID, challengeId, noop, "127.0.0.1");
    verify(challenges, never()).saveAndFlush(any());
    verify(auditService, never()).record(any(), any(), any(), any(), any(), any(), any(), any());
  }
}
