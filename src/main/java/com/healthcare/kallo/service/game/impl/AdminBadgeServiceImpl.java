package com.healthcare.kallo.service.game.impl;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.game.AdminGameVersionedReasonRequest;
import com.healthcare.kallo.dto.request.game.CreateBadgeRequest;
import com.healthcare.kallo.dto.request.game.UpdateBadgeRequest;
import com.healthcare.kallo.dto.response.game.AdminBadgeResponse;
import com.healthcare.kallo.dto.response.game.AdminBadgeResponse.LinkedChallenge;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.game.Badge;
import com.healthcare.kallo.model.game.Challenge;
import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import com.healthcare.kallo.repository.food.IngredientSpecifications;
import com.healthcare.kallo.repository.game.BadgeRepository;
import com.healthcare.kallo.repository.game.ChallengeRepository;
import com.healthcare.kallo.repository.game.UserBadgeRepository;
import com.healthcare.kallo.service.admin.AdminAuditService;
import com.healthcare.kallo.service.game.AdminBadgeService;
import com.healthcare.kallo.service.game.AdminGameValidation;
import com.healthcare.kallo.service.game.BadgeRuleCatalog;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminBadgeServiceImpl implements AdminBadgeService {
  private static final String TARGET_TYPE = "BADGE";
  private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z][A-Z0-9_]{1,49}$");
  private static final Set<String> ALLOWED_SORTS = Set.of("sortOrder", "code", "name", "points");

  private final BadgeRepository badges;
  private final UserBadgeRepository userBadges;
  private final ChallengeRepository challenges;
  private final AdminAuditService auditService;
  private final Clock clock;

  public AdminBadgeServiceImpl(
      BadgeRepository badges,
      UserBadgeRepository userBadges,
      ChallengeRepository challenges,
      AdminAuditService auditService,
      Clock clock) {
    this.badges = badges;
    this.userBadges = userBadges;
    this.challenges = challenges;
    this.auditService = auditService;
    this.clock = clock;
  }

  @Override
  @Transactional(readOnly = true)
  public PageResponse<AdminBadgeResponse> list(
      String q,
      Boolean active,
      BadgeRuleType ruleType,
      boolean includeStats,
      String sort,
      int page,
      int size) {
    AdminGameValidation.validatePage(page, size);
    if (q != null && q.trim().length() > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }

    Specification<Badge> spec =
        (root, query, cb) -> {
          List<Predicate> predicates = new ArrayList<>();
          if (q != null && !q.isBlank()) {
            String pattern =
                "%" + IngredientSpecifications.escapeLike(q.trim().toLowerCase(Locale.ROOT)) + "%";
            predicates.add(
                cb.or(
                    cb.like(cb.lower(root.get("code")), pattern, '\\'),
                    cb.like(cb.lower(root.get("name")), pattern, '\\')));
          }
          if (active != null) {
            predicates.add(cb.equal(root.get("active"), active));
          }
          if (ruleType != null) {
            predicates.add(cb.equal(root.get("ruleType"), ruleType));
          }
          return cb.and(predicates.toArray(Predicate[]::new));
        };

    Sort parsedSort =
        AdminGameValidation.parseSort(sort, ALLOWED_SORTS, "sortOrder", Sort.Direction.ASC, "code");
    Page<Badge> result = badges.findAll(spec, PageRequest.of(page, size, parsedSort));

    List<UUID> ids = result.getContent().stream().map(Badge::getId).toList();
    Map<UUID, Long> earnedMap = new HashMap<>();
    Map<UUID, Long> linkedMap = new HashMap<>();
    if (!ids.isEmpty()) {
      for (Object[] row : userBadges.countEarnedByBadgeIds(ids)) {
        earnedMap.put((UUID) row[0], ((Number) row[1]).longValue());
      }
      if (includeStats) {
        for (Object[] row : challenges.countLinkedByBadgeIds(ids)) {
          linkedMap.put((UUID) row[0], ((Number) row[1]).longValue());
        }
      }
    }

    return AdminGameValidation.toPageResponse(
        result.map(
            badge -> {
              long earnedCount = earnedMap.getOrDefault(badge.getId(), 0L);
              Long reportedEarned = includeStats ? earnedCount : null;
              Long reportedLinked = includeStats ? linkedMap.getOrDefault(badge.getId(), 0L) : null;
              return toResponse(badge, earnedCount > 0, reportedEarned, reportedLinked, null);
            }));
  }

  @Override
  @Transactional(readOnly = true)
  public AdminBadgeResponse getDetail(UUID badgeId) {
    Badge badge = findBadge(badgeId);
    return toDetailResponse(badge, true);
  }

  @Override
  @Transactional
  public AdminBadgeResponse create(UUID actorId, CreateBadgeRequest request, String ipAddress) {
    String code = request.code().trim();
    if (!CODE_PATTERN.matcher(code).matches()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("code", "code must match ^[A-Z][A-Z0-9_]{1,49}$"));
    }
    String name = AdminGameValidation.requireSingleLine(request.name(), "name", 2, 100);
    String description = AdminGameValidation.requireText(request.description(), "description", 1, 500);
    String iconKey = AdminGameValidation.normalizeOptionalIconKey(request.iconKey());
    BadgeRuleCatalog.validateRuleAndThreshold(request.ruleType(), request.threshold());

    boolean active = Boolean.TRUE.equals(request.active());
    if (active && !BadgeRuleCatalog.isSupported(request.ruleType())) {
      throw new BusinessException(ErrorCode.BADGE_RULE_NOT_SUPPORTED);
    }
    if (badges.existsByCode(code)) {
      throw new BusinessException(ErrorCode.BADGE_CODE_EXISTS);
    }

    int sortOrder =
        request.sortOrder() != null ? request.sortOrder() : badges.findMaxSortOrder() + 1;
    if (sortOrder > 9999) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("sortOrder", "sortOrder must be at most 9999"));
    }

    Badge badge = new Badge();
    badge.setCode(code);
    badge.setName(name);
    badge.setDescription(description);
    badge.setIconKey(iconKey);
    badge.setRuleType(request.ruleType());
    badge.setThreshold(request.threshold());
    badge.setPoints(request.points());
    badge.setActive(active);
    badge.setSortOrder(sortOrder);

    Badge saved = badges.saveAndFlush(badge);
    auditService.record(
        actorId,
        AdminAction.BADGE_CREATED,
        TARGET_TYPE,
        saved.getId(),
        saved.getCode(),
        null,
        snapshot(saved),
        ipAddress);
    return toResponse(saved, false, 0L, 0L, List.of());
  }

  @Override
  @Transactional
  public AdminBadgeResponse update(
      UUID actorId, UUID badgeId, UpdateBadgeRequest request, String ipAddress) {
    String name = AdminGameValidation.requireSingleLine(request.name(), "name", 2, 100);
    String description = AdminGameValidation.requireText(request.description(), "description", 1, 500);
    String iconKey = AdminGameValidation.normalizeOptionalIconKey(request.iconKey());
    BadgeRuleCatalog.validateRuleAndThreshold(request.ruleType(), request.threshold());

    Badge badge = findBadge(badgeId);
    if (!Objects.equals(badge.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }

    long earnedCount = userBadges.countByBadgeId(badgeId);
    boolean ruleChanged =
        badge.getRuleType() != request.ruleType()
            || !Objects.equals(badge.getThreshold(), request.threshold());
    if (earnedCount > 0 && ruleChanged) {
      throw new BusinessException(ErrorCode.BADGE_LOCKED);
    }

    boolean targetActive = Boolean.TRUE.equals(request.active());
    if (targetActive && !BadgeRuleCatalog.isSupported(request.ruleType())) {
      throw new BusinessException(ErrorCode.BADGE_RULE_NOT_SUPPORTED);
    }

    boolean activeChanged = badge.isActive() != targetActive;
    if (activeChanged && !targetActive) {
      ensureNoActiveLinkedChallenges(badgeId);
    }

    boolean pointsChanged = badge.getPoints() != request.points();
    boolean otherChanged =
        !Objects.equals(badge.getName(), name)
            || !Objects.equals(badge.getDescription(), description)
            || !Objects.equals(badge.getIconKey(), iconKey)
            || badge.getSortOrder() != request.sortOrder();

    if (!ruleChanged && !pointsChanged && !activeChanged && !otherChanged) {
      return toDetailResponse(badge, false);
    }

    String normalizedReason = null;
    if (ruleChanged || pointsChanged || activeChanged) {
      normalizedReason = AdminGameValidation.requireReason(request.reason());
    } else if (request.reason() != null && !request.reason().isBlank()) {
      normalizedReason = request.reason().trim();
    }

    Map<String, Object> before = snapshot(badge);
    badge.setName(name);
    badge.setDescription(description);
    badge.setIconKey(iconKey);
    badge.setRuleType(request.ruleType());
    badge.setThreshold(request.threshold());
    badge.setPoints(request.points());
    badge.setActive(targetActive);
    badge.setSortOrder(request.sortOrder());

    Badge saved = badges.saveAndFlush(badge);
    Map<String, Object> metadata = AdminGameValidation.diffMetadata(before, snapshot(saved));
    AdminAction action =
        (!ruleChanged && !pointsChanged && !otherChanged && activeChanged)
            ? AdminAction.BADGE_STATUS_CHANGED
            : AdminAction.BADGE_UPDATED;
    auditService.record(
        actorId,
        action,
        TARGET_TYPE,
        saved.getId(),
        saved.getCode(),
        normalizedReason,
        metadata,
        ipAddress);
    return toDetailResponse(saved, false);
  }

  @Override
  @Transactional
  public AdminBadgeResponse deactivate(
      UUID actorId, UUID badgeId, AdminGameVersionedReasonRequest request, String ipAddress) {
    return changeStatus(actorId, badgeId, request, false, ipAddress);
  }

  @Override
  @Transactional
  public AdminBadgeResponse activate(
      UUID actorId, UUID badgeId, AdminGameVersionedReasonRequest request, String ipAddress) {
    return changeStatus(actorId, badgeId, request, true, ipAddress);
  }

  private AdminBadgeResponse changeStatus(
      UUID actorId,
      UUID badgeId,
      AdminGameVersionedReasonRequest request,
      boolean targetActive,
      String ipAddress) {
    Badge badge = findBadge(badgeId);
    if (!Objects.equals(badge.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }
    if (badge.isActive() == targetActive) {
      return toDetailResponse(badge, false);
    }
    String reason = AdminGameValidation.requireReason(request.reason());
    if (targetActive && !BadgeRuleCatalog.isSupported(badge.getRuleType())) {
      throw new BusinessException(ErrorCode.BADGE_RULE_NOT_SUPPORTED);
    }
    if (!targetActive) {
      ensureNoActiveLinkedChallenges(badgeId);
    }

    boolean beforeActive = badge.isActive();
    badge.setActive(targetActive);
    Badge saved = badges.saveAndFlush(badge);

    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("before", Map.of("active", beforeActive));
    metadata.put("after", Map.of("active", targetActive));
    auditService.record(
        actorId,
        AdminAction.BADGE_STATUS_CHANGED,
        TARGET_TYPE,
        saved.getId(),
        saved.getCode(),
        reason,
        metadata,
        ipAddress);
    return toDetailResponse(saved, false);
  }

  private void ensureNoActiveLinkedChallenges(UUID badgeId) {
    LocalDate today = LocalDate.now(clock.withZone(AdminGameValidation.ADMIN_ZONE));
    List<Challenge> activeLinked = challenges.findActiveLinkedToBadge(badgeId, today);
    if (!activeLinked.isEmpty()) {
      List<Map<String, Object>> challengeItems =
          activeLinked.stream()
              .map(c -> Map.<String, Object>of("id", c.getId(), "title", c.getTitle()))
              .toList();
      throw new BusinessException(
          ErrorCode.BADGE_LINKED_TO_ACTIVE_CHALLENGE, Map.of("challenges", challengeItems));
    }
  }

  private Badge findBadge(UUID badgeId) {
    return badges
        .findById(badgeId)
        .orElseThrow(() -> new BusinessException(ErrorCode.BADGE_NOT_FOUND));
  }

  private AdminBadgeResponse toDetailResponse(Badge badge, boolean includeLinkedChallenges) {
    long earnedCount = userBadges.countByBadgeId(badge.getId());
    long linkedCount = challenges.countByBadgeId(badge.getId());
    List<LinkedChallenge> linked = null;
    if (includeLinkedChallenges) {
      linked =
          challenges.findByBadgeIdOrderByEndDateDescIdAsc(badge.getId()).stream()
              .map(
                  c ->
                      new LinkedChallenge(
                          c.getId(), c.getTitle(), c.isActive(), c.getStartDate(), c.getEndDate()))
              .toList();
    }
    return toResponse(badge, earnedCount > 0, earnedCount, linkedCount, linked);
  }

  private AdminBadgeResponse toResponse(
      Badge badge,
      boolean locked,
      Long earnedCount,
      Long linkedChallengeCount,
      List<LinkedChallenge> linkedChallenges) {
    return new AdminBadgeResponse(
        badge.getId(),
        badge.getCode(),
        badge.getName(),
        badge.getDescription(),
        badge.getIconKey(),
        badge.getRuleType(),
        badge.getThreshold(),
        badge.getPoints(),
        badge.isActive(),
        badge.getSortOrder(),
        BadgeRuleCatalog.isSupported(badge.getRuleType()),
        locked,
        earnedCount,
        linkedChallengeCount,
        linkedChallenges,
        badge.getVersion(),
        badge.getCreatedAt(),
        badge.getUpdatedAt());
  }

  private static Map<String, Object> snapshot(Badge b) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("code", b.getCode());
    m.put("name", b.getName());
    m.put("description", b.getDescription());
    m.put("iconKey", b.getIconKey());
    m.put("ruleType", b.getRuleType() != null ? b.getRuleType().name() : null);
    m.put("threshold", b.getThreshold());
    m.put("points", b.getPoints());
    m.put("active", b.isActive());
    m.put("sortOrder", b.getSortOrder());
    return m;
  }
}
