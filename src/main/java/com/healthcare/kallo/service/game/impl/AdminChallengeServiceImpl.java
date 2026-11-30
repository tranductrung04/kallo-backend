package com.healthcare.kallo.service.game.impl;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.game.AdminGameVersionedReasonRequest;
import com.healthcare.kallo.dto.request.game.CreateChallengeRequest;
import com.healthcare.kallo.dto.request.game.UpdateChallengeRequest;
import com.healthcare.kallo.dto.response.game.AdminChallengeResponse;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.game.Badge;
import com.healthcare.kallo.model.game.Challenge;
import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import com.healthcare.kallo.model.game.enums.ChallengeMetric;
import com.healthcare.kallo.model.game.enums.ChallengeStatus;
import com.healthcare.kallo.model.game.enums.ChallengeTimeState;
import com.healthcare.kallo.repository.food.IngredientSpecifications;
import com.healthcare.kallo.repository.game.BadgeRepository;
import com.healthcare.kallo.repository.game.ChallengeRepository;
import com.healthcare.kallo.repository.game.UserChallengeRepository;
import com.healthcare.kallo.service.admin.AdminAuditService;
import com.healthcare.kallo.service.game.AdminChallengeService;
import com.healthcare.kallo.service.game.AdminGameValidation;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminChallengeServiceImpl implements AdminChallengeService {
  private static final String TARGET_TYPE = "CHALLENGE";
  private static final long MAX_DURATION_DAYS = 366L;
  private static final int MAX_STEPS_TARGET = 10_000_000;
  private static final Set<String> ALLOWED_SORTS =
      Set.of("endDate", "startDate", "title", "createdAt");

  private final ChallengeRepository challenges;
  private final BadgeRepository badges;
  private final UserChallengeRepository userChallenges;
  private final AdminAuditService auditService;
  private final Clock clock;

  public AdminChallengeServiceImpl(
      ChallengeRepository challenges,
      BadgeRepository badges,
      UserChallengeRepository userChallenges,
      AdminAuditService auditService,
      Clock clock) {
    this.challenges = challenges;
    this.badges = badges;
    this.userChallenges = userChallenges;
    this.auditService = auditService;
    this.clock = clock;
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<AdminChallengeResponse> list(
      String q,
      Boolean active,
      ChallengeMetric metric,
      ChallengeTimeState state,
      boolean includeStats,
      String sort,
      int page,
      int size) {
    AdminGameValidation.validatePage(page, size);
    if (q != null && q.trim().length() > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }

    LocalDate today = todayVn();
    Specification<Challenge> spec =
        (root, query, cb) -> {
          List<Predicate> predicates = new ArrayList<>();
          if (q != null && !q.isBlank()) {
            String pattern =
                "%" + IngredientSpecifications.escapeLike(q.trim().toLowerCase(Locale.ROOT)) + "%";
            predicates.add(cb.like(cb.lower(root.get("title")), pattern, '\\'));
          }
          if (active != null) {
            predicates.add(cb.equal(root.get("active"), active));
          }
          if (metric != null) {
            predicates.add(cb.equal(root.get("metric"), metric));
          }
          if (state != null) {
            switch (state) {
              case UPCOMING -> predicates.add(cb.greaterThan(root.get("startDate"), today));
              case ONGOING -> {
                predicates.add(cb.lessThanOrEqualTo(root.get("startDate"), today));
                predicates.add(cb.greaterThanOrEqualTo(root.get("endDate"), today));
              }
              case ENDED -> predicates.add(cb.lessThan(root.get("endDate"), today));
            }
          }
          return cb.and(predicates.toArray(Predicate[]::new));
        };

    Sort parsedSort =
        AdminGameValidation.parseSort(sort, ALLOWED_SORTS, "endDate", Sort.Direction.DESC, "id");
    Page<Challenge> result = challenges.findAll(spec, PageRequest.of(page, size, parsedSort));

    List<UUID> ids = result.getContent().stream().map(Challenge::getId).toList();
    Map<UUID, long[]> statsMap = new HashMap<>();
    if (!ids.isEmpty()) {
      for (Object[] row : userChallenges.countParticipationStatsByChallengeIds(ids)) {
        long participants = ((Number) row[1]).longValue();
        long completed = row[2] == null ? 0L : ((Number) row[2]).longValue();
        statsMap.put((UUID) row[0], new long[] {participants, completed});
      }
    }

    return AdminGameValidation.toPageResponse(
        result.map(
            c -> {
              long[] counts = statsMap.getOrDefault(c.getId(), new long[] {0L, 0L});
              boolean locked = counts[0] > 0;
              return toResponse(
                  c,
                  today,
                  locked,
                  includeStats ? counts[0] : null,
                  includeStats ? counts[1] : null);
            }));
  }

  @Override
  @Transactional(readOnly = true)
  public AdminChallengeResponse getDetail(UUID challengeId) {
    Challenge challenge = findChallenge(challengeId);
    return toDetailResponse(challenge);
  }

  @Override
  @Transactional
  public AdminChallengeResponse create(
      UUID actorId, CreateChallengeRequest request, String ipAddress) {
    String title = AdminGameValidation.requireSingleLine(request.title(), "title", 2, 150);
    String description =
        AdminGameValidation.requireText(request.description(), "description", 1, 1000);
    LocalDate today = todayVn();
    validateDatesAndTarget(
        request.startDate(), request.endDate(), request.metric(), request.targetValue(), today, true);
    Badge linkedBadge = resolveBadge(request.badgeId());

    Challenge challenge = new Challenge();
    challenge.setTitle(title);
    challenge.setDescription(description);
    challenge.setMetric(request.metric());
    challenge.setTargetValue(request.targetValue());
    challenge.setStartDate(request.startDate());
    challenge.setEndDate(request.endDate());
    challenge.setPointsReward(request.pointsReward());
    challenge.setBadge(linkedBadge);
    challenge.setActive(Boolean.TRUE.equals(request.active()));

    Challenge saved = challenges.saveAndFlush(challenge);
    auditService.record(
        actorId,
        AdminAction.CHALLENGE_CREATED,
        TARGET_TYPE,
        saved.getId(),
        null,
        null,
        snapshot(saved),
        ipAddress);
    return toResponse(saved, today, false, 0L, 0L);
  }

  @Override
  @Transactional
  public AdminChallengeResponse update(
      UUID actorId, UUID challengeId, UpdateChallengeRequest request, String ipAddress) {
    String title = AdminGameValidation.requireSingleLine(request.title(), "title", 2, 150);
    String description =
        AdminGameValidation.requireText(request.description(), "description", 1, 1000);
    LocalDate today = todayVn();
    validateDatesAndTarget(
        request.startDate(), request.endDate(), request.metric(), request.targetValue(), today, false);

    Challenge challenge = findChallenge(challengeId);
    if (!Objects.equals(challenge.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }

    long participantCount = userChallenges.countByChallengeId(challengeId);
    boolean hasParticipants = participantCount > 0;
    boolean metricOrTargetChanged =
        challenge.getMetric() != request.metric()
            || challenge.getTargetValue() != request.targetValue();
    if (hasParticipants && metricOrTargetChanged) {
      throw new BusinessException(ErrorCode.CHALLENGE_LOCKED);
    }

    if (hasParticipants) {
      Optional<LocalDate> earliestJoined = userChallenges.findEarliestJoinedLocalDate(challengeId);
      if (earliestJoined.isPresent() && request.startDate().isAfter(earliestJoined.get())) {
        throw new BusinessException(
            ErrorCode.CHALLENGE_DATES_LOCKED,
            Map.of("earliestJoinedLocalDate", earliestJoined.get().toString()));
      }
      if (!Objects.equals(request.endDate(), challenge.getEndDate())
          && request.endDate().isBefore(today)) {
        throw new BusinessException(
            ErrorCode.CHALLENGE_DATES_LOCKED,
            Map.of("today", today.toString()));
      }
    }

    UUID currentBadgeId = challenge.getBadge() == null ? null : challenge.getBadge().getId();
    boolean badgeChanged = !Objects.equals(currentBadgeId, request.badgeId());
    Badge linkedBadge = badgeChanged ? resolveBadge(request.badgeId()) : challenge.getBadge();

    boolean targetActive = Boolean.TRUE.equals(request.active());
    boolean sensitiveChanged =
        metricOrTargetChanged
            || !Objects.equals(challenge.getStartDate(), request.startDate())
            || !Objects.equals(challenge.getEndDate(), request.endDate())
            || challenge.getPointsReward() != request.pointsReward()
            || badgeChanged
            || challenge.isActive() != targetActive;
    boolean otherChanged =
        !Objects.equals(challenge.getTitle(), title)
            || !Objects.equals(challenge.getDescription(), description);

    if (!sensitiveChanged && !otherChanged) {
      return toDetailResponse(challenge);
    }

    String normalizedReason = null;
    if (sensitiveChanged) {
      normalizedReason = AdminGameValidation.requireReason(request.reason());
    } else if (request.reason() != null && !request.reason().isBlank()) {
      normalizedReason = request.reason().trim();
    }

    boolean onlyActiveChanged =
        !otherChanged
            && !metricOrTargetChanged
            && Objects.equals(challenge.getStartDate(), request.startDate())
            && Objects.equals(challenge.getEndDate(), request.endDate())
            && challenge.getPointsReward() == request.pointsReward()
            && !badgeChanged
            && challenge.isActive() != targetActive;

    Map<String, Object> before = snapshot(challenge);
    challenge.setTitle(title);
    challenge.setDescription(description);
    challenge.setMetric(request.metric());
    challenge.setTargetValue(request.targetValue());
    challenge.setStartDate(request.startDate());
    challenge.setEndDate(request.endDate());
    challenge.setPointsReward(request.pointsReward());
    challenge.setBadge(linkedBadge);
    challenge.setActive(targetActive);

    Challenge saved = challenges.saveAndFlush(challenge);
    Map<String, Object> metadata = AdminGameValidation.diffMetadata(before, snapshot(saved));
    AdminAction action;
    if (onlyActiveChanged) {
      action = AdminAction.CHALLENGE_STATUS_CHANGED;
      metadata.put("participantCount", participantCount);
    } else {
      action = AdminAction.CHALLENGE_UPDATED;
    }

    auditService.record(
        actorId, action, TARGET_TYPE, saved.getId(), null, normalizedReason, metadata, ipAddress);
    return toDetailResponse(saved);
  }

  @Override
  @Transactional
  public AdminChallengeResponse deactivate(
      UUID actorId, UUID challengeId, AdminGameVersionedReasonRequest request, String ipAddress) {
    return changeStatus(actorId, challengeId, request, false, ipAddress);
  }

  @Override
  @Transactional
  public AdminChallengeResponse activate(
      UUID actorId, UUID challengeId, AdminGameVersionedReasonRequest request, String ipAddress) {
    return changeStatus(actorId, challengeId, request, true, ipAddress);
  }

  private AdminChallengeResponse changeStatus(
      UUID actorId,
      UUID challengeId,
      AdminGameVersionedReasonRequest request,
      boolean targetActive,
      String ipAddress) {
    Challenge challenge = findChallenge(challengeId);
    if (!Objects.equals(challenge.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }
    if (challenge.isActive() == targetActive) {
      return toDetailResponse(challenge);
    }
    String reason = AdminGameValidation.requireReason(request.reason());
    long participantCount = userChallenges.countByChallengeId(challengeId);

    boolean beforeActive = challenge.isActive();
    challenge.setActive(targetActive);
    Challenge saved = challenges.saveAndFlush(challenge);

    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("before", Map.of("active", beforeActive));
    metadata.put("after", Map.of("active", targetActive));
    metadata.put("participantCount", participantCount);
    auditService.record(
        actorId,
        AdminAction.CHALLENGE_STATUS_CHANGED,
        TARGET_TYPE,
        saved.getId(),
        null,
        reason,
        metadata,
        ipAddress);
    return toDetailResponse(saved);
  }

  private Badge resolveBadge(UUID id) {
    if (id == null) return null;
    Badge badge =
        badges.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.BADGE_NOT_FOUND));
    if (!badge.isActive() || badge.getRuleType() != BadgeRuleType.CHALLENGE) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    return badge;
  }

  private void validateDatesAndTarget(
      LocalDate start,
      LocalDate end,
      ChallengeMetric metric,
      int targetValue,
      LocalDate today,
      boolean isCreate) {
    if (end.isBefore(start)) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    long durationDays = ChronoUnit.DAYS.between(start, end) + 1;
    if (durationDays > MAX_DURATION_DAYS) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("endDate", "challenge duration must not exceed " + MAX_DURATION_DAYS + " days"));
    }
    if (isCreate && end.isBefore(today)) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("endDate", "endDate must not be in the past"));
    }
    if (metric == ChallengeMetric.STEPS_TOTAL) {
      if (targetValue < 1 || targetValue > MAX_STEPS_TARGET) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR,
            Map.of("targetValue", "STEPS_TOTAL targetValue must be between 1 and " + MAX_STEPS_TARGET));
      }
    } else if (targetValue < 1 || targetValue > durationDays) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("targetValue", "targetValue must be between 1 and challenge duration (" + durationDays + " days)"));
    }
  }

  private Challenge findChallenge(UUID challengeId) {
    return challenges
        .findById(challengeId)
        .orElseThrow(() -> new BusinessException(ErrorCode.CHALLENGE_NOT_FOUND));
  }

  private LocalDate todayVn() {
    return LocalDate.now(clock.withZone(AdminGameValidation.ADMIN_ZONE));
  }

  private AdminChallengeResponse toDetailResponse(Challenge challenge) {
    long participants = userChallenges.countByChallengeId(challenge.getId());
    long completed =
        userChallenges.countByChallengeIdAndStatus(challenge.getId(), ChallengeStatus.COMPLETED);
    return toResponse(challenge, todayVn(), participants > 0, participants, completed);
  }

  private AdminChallengeResponse toResponse(
      Challenge challenge,
      LocalDate today,
      boolean locked,
      Long participantCount,
      Long completedCount) {
    return new AdminChallengeResponse(
        challenge.getId(),
        challenge.getTitle(),
        challenge.getDescription(),
        challenge.getMetric(),
        challenge.getTargetValue(),
        challenge.getTargetValue(),
        challenge.getStartDate(),
        challenge.getEndDate(),
        challenge.getPointsReward(),
        challenge.getBadge() == null ? null : challenge.getBadge().getId(),
        challenge.isActive(),
        AdminGameValidation.challengeState(challenge.getStartDate(), challenge.getEndDate(), today),
        locked,
        participantCount,
        completedCount,
        challenge.getVersion(),
        challenge.getCreatedAt(),
        challenge.getUpdatedAt());
  }

  private static Map<String, Object> snapshot(Challenge c) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("title", c.getTitle());
    m.put("description", c.getDescription());
    m.put("metric", c.getMetric() != null ? c.getMetric().name() : null);
    m.put("targetValue", c.getTargetValue());
    m.put("startDate", c.getStartDate() != null ? c.getStartDate().toString() : null);
    m.put("endDate", c.getEndDate() != null ? c.getEndDate().toString() : null);
    m.put("pointsReward", c.getPointsReward());
    m.put("badgeId", c.getBadge() != null ? c.getBadge().getId().toString() : null);
    m.put("active", c.isActive());
    return m;
  }
}
