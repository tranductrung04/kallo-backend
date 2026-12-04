package com.healthcare.kallo.service.game;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.config.GameProperties;
import com.healthcare.kallo.dto.request.game.AdjustPointsRequest;
import com.healthcare.kallo.dto.request.game.AdjustStreakRequest;
import com.healthcare.kallo.dto.request.game.PreviewStreakRequest;
import com.healthcare.kallo.dto.response.game.AdminAdjustmentHistoryItem;
import com.healthcare.kallo.dto.response.game.AdminPointTransactionItem;
import com.healthcare.kallo.dto.response.game.AdminPointsAdjustmentResponse;
import com.healthcare.kallo.dto.response.game.AdminPointsAdjustmentResponse.PointsSnapshot;
import com.healthcare.kallo.dto.response.game.AdminStreakAdjustmentResponse;
import com.healthcare.kallo.dto.response.game.AdminStreakAdjustmentResponse.BadgeRef;
import com.healthcare.kallo.dto.response.game.AdminStreakAdjustmentResponse.StreakSnapshot;
import com.healthcare.kallo.dto.response.game.AdminUserGameStateResponse;
import com.healthcare.kallo.dto.response.game.AdminUserGameStateResponse.PointsState;
import com.healthcare.kallo.dto.response.game.AdminUserGameStateResponse.StreakOverrideItem;
import com.healthcare.kallo.dto.response.game.AdminUserGameStateResponse.StreakState;
import com.healthcare.kallo.dto.response.game.StreakResponse;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.game.Badge;
import com.healthcare.kallo.model.game.GameAdjustment;
import com.healthcare.kallo.model.game.Streak;
import com.healthcare.kallo.model.game.StreakDayOverride;
import com.healthcare.kallo.model.game.StreakDayOverrideId;
import com.healthcare.kallo.model.game.UserBadge;
import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import com.healthcare.kallo.model.game.enums.GameAdjustmentKind;
import com.healthcare.kallo.model.game.enums.StreakAdjustmentOp;
import com.healthcare.kallo.model.game.enums.StreakOverrideKind;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.game.BadgeRepository;
import com.healthcare.kallo.repository.game.GameAdjustmentRepository;
import com.healthcare.kallo.repository.game.PointTransactionRepository;
import com.healthcare.kallo.repository.game.PointTransactionRepository.PointSum;
import com.healthcare.kallo.repository.game.StreakDayOverrideRepository;
import com.healthcare.kallo.repository.game.StreakRepository;
import com.healthcare.kallo.repository.game.UserBadgeRepository;
import com.healthcare.kallo.service.admin.AdminAuditService;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminGameAdjustmentService {
  private static final String TARGET_TYPE = "USER";
  private static final int MAX_STREAK_DAYS_PER_ADJUSTMENT = 31;
  private static final long MAX_OVERRIDES_PER_USER = 100L;

  private final UserRepository users;
  private final PointTransactionRepository pointTransactions;
  private final PointService pointService;
  private final StreakRepository streaks;
  private final StreakDayOverrideRepository streakOverrides;
  private final StreakEffectiveDates effectiveDates;
  private final StreakCalculator streakCalculator;
  private final StreakService streakService;
  private final UserBadgeRepository userBadges;
  private final BadgeRepository badges;
  private final GameAdjustmentRepository gameAdjustments;
  private final AdminAuditService auditService;
  private final UserDayResolver userDayResolver;
  private final GameProperties properties;
  private final Clock clock;
  private final EntityManager entityManager;

  public AdminGameAdjustmentService(
      UserRepository users,
      PointTransactionRepository pointTransactions,
      PointService pointService,
      StreakRepository streaks,
      StreakDayOverrideRepository streakOverrides,
      StreakEffectiveDates effectiveDates,
      StreakCalculator streakCalculator,
      StreakService streakService,
      UserBadgeRepository userBadges,
      BadgeRepository badges,
      GameAdjustmentRepository gameAdjustments,
      AdminAuditService auditService,
      UserDayResolver userDayResolver,
      GameProperties properties,
      Clock clock,
      EntityManager entityManager) {
    this.users = users;
    this.pointTransactions = pointTransactions;
    this.pointService = pointService;
    this.streaks = streaks;
    this.streakOverrides = streakOverrides;
    this.effectiveDates = effectiveDates;
    this.streakCalculator = streakCalculator;
    this.streakService = streakService;
    this.userBadges = userBadges;
    this.badges = badges;
    this.gameAdjustments = gameAdjustments;
    this.auditService = auditService;
    this.userDayResolver = userDayResolver;
    this.properties = properties;
    this.clock = clock;
    this.entityManager = entityManager;
  }

  @Transactional(readOnly = true)
  public AdminUserGameStateResponse getUserGameState(UUID userId) {
    User user = requireUser(userId);
    WeekWindow week = currentWeekWindow();
    long allTime = pointTransactions.sumAllByUser(userId);
    long thisWeek = Math.max(0L, rawWeekPoints(userId, week));

    LocalDate today = userDayResolver.today(user);
    LocalDate windowStart = today.minusDays(properties.streak().windowDays() - 1L);
    StreakResponse currentStreak = streakService.get(userId);
    List<StreakOverrideItem> overrides =
        streakOverrides.findInRange(userId, windowStart, today).stream()
            .map(o -> new StreakOverrideItem(o.getId().getLocalDate(), o.getKind()))
            .toList();

    long badgesEarned = userBadges.countByUserId(userId);
    List<AdminAdjustmentHistoryItem> recent =
        gameAdjustments.findTop10ByUserIdOrderByCreatedAtDescIdDesc(userId).stream()
            .map(AdminGameAdjustmentService::toHistoryItem)
            .toList();

    return new AdminUserGameStateResponse(
        userId,
        new PointsState(allTime, thisWeek, week.startDate(), week.endDate()),
        new StreakState(
            currentStreak.currentStreak(),
            currentStreak.longestStreak(),
            currentStreak.lastCompletedDate(),
            currentStreak.todayCompleted(),
            currentStreak.atRisk(),
            overrides),
        badgesEarned,
        recent);
  }

  @Transactional(readOnly = true)
  public PageResponse<AdminPointTransactionItem> listPointTransactions(
      UUID userId, int page, int size) {
    requireUser(userId);
    AdminGameValidation.validatePage(page, size);
    Page<AdminPointTransactionItem> result =
        pointTransactions
            .findByUserIdOrderByOccurredAtDescIdDesc(userId, PageRequest.of(page, size))
            .map(
                p ->
                    new AdminPointTransactionItem(
                        p.getId(),
                        p.getPoints(),
                        p.getSourceType(),
                        p.getSourceId(),
                        p.getOccurredAt()));
    return AdminGameValidation.toPageResponse(result);
  }

  @Transactional(readOnly = true)
  public PageResponse<AdminAdjustmentHistoryItem> listAdjustments(
      UUID userId, int page, int size) {
    requireUser(userId);
    AdminGameValidation.validatePage(page, size);
    return AdminGameValidation.toPageResponse(
        gameAdjustments
            .findByUserIdOrderByCreatedAtDescIdDesc(userId, PageRequest.of(page, size))
            .map(AdminGameAdjustmentService::toHistoryItem));
  }

  @Transactional
  public AdminPointsAdjustmentResponse adjustPoints(
      UUID actorId, UUID userId, AdjustPointsRequest request, String ipAddress) {
    requireAdjustmentsEnabled();
    preventSelfAdjustment(actorId, userId);
    requireUser(userId);

    int delta = request.delta();
    int maxDelta = properties.admin().maxPointsAdjustment();
    if (delta == 0 || Math.abs((long) delta) > maxDelta) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("delta", "delta must be non-zero with magnitude at most " + maxDelta));
    }
    String reason = AdminGameValidation.requireReason(request.reason());

    acquireAdvisoryLock("game:points:" + userId);

    String hash = sha256("POINTS|" + userId + "|" + delta + "|" + reason);
    Optional<GameAdjustment> existingOpt =
        gameAdjustments.findByActorIdAndClientRequestId(actorId, request.clientRequestId());
    if (existingOpt.isPresent()) {
      GameAdjustment existing = existingOpt.get();
      if (!Objects.equals(existing.getRequestHash(), hash)) {
        throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
      }
      return replayPoints(existing);
    }

    long allTimeBefore = pointTransactions.sumAllByUser(userId);
    if (allTimeBefore + delta < 0) {
      throw new BusinessException(
          ErrorCode.POINTS_WOULD_GO_NEGATIVE, Map.of("currentAllTime", allTimeBefore));
    }

    WeekWindow week = currentWeekWindow();
    long rawWeekBefore = rawWeekPoints(userId, week);
    long thisWeekBefore = Math.max(0L, rawWeekBefore);
    long allTimeAfter = allTimeBefore + delta;
    long thisWeekAfter = Math.max(0L, rawWeekBefore + delta);

    GameAdjustment adjustment = new GameAdjustment();
    adjustment.setUserId(userId);
    adjustment.setActorId(actorId);
    adjustment.setKind(GameAdjustmentKind.POINTS);
    adjustment.setPointsDelta(delta);
    adjustment.setResetLongest(false);
    adjustment.setReason(reason);
    adjustment.setClientRequestId(request.clientRequestId());
    adjustment.setRequestHash(hash);
    adjustment.setBeforeState(pointsStateMap(allTimeBefore, thisWeekBefore));
    adjustment.setAfterState(pointsStateMap(allTimeAfter, thisWeekAfter));
    GameAdjustment saved = gameAdjustments.saveAndFlush(adjustment);

    pointService.adjust(userId, saved.getId(), delta);

    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("adjustmentId", saved.getId().toString());
    metadata.put("delta", delta);
    metadata.put("allTimeBefore", allTimeBefore);
    metadata.put("allTimeAfter", allTimeAfter);
    metadata.put("reason", reason);
    auditService.record(
        actorId,
        AdminAction.GAME_POINTS_ADJUSTED,
        TARGET_TYPE,
        userId,
        null,
        reason,
        metadata,
        ipAddress);

    return new AdminPointsAdjustmentResponse(
        saved.getId(),
        GameAdjustmentKind.POINTS,
        delta,
        new PointsSnapshot(allTimeBefore, thisWeekBefore),
        new PointsSnapshot(allTimeAfter, thisWeekAfter),
        false,
        saved.getCreatedAt());
  }

  @Transactional(readOnly = true)
  public AdminStreakAdjustmentResponse previewStreak(
      UUID actorId, UUID userId, PreviewStreakRequest request) {
    requireAdjustmentsEnabled();
    preventSelfAdjustment(actorId, userId);
    User user = requireUser(userId);
    boolean resetLongest = Boolean.TRUE.equals(request.resetLongest());
    StreakWindow streakWindow =
        validateStreakRequest(user, request.op(), request.from(), request.to(), resetLongest);

    StreakResponse beforeResponse = streakService.get(userId);
    int storedLongest = streaks.findById(userId).map(Streak::getLongestStreak).orElse(0);

    StreakSimulation sim =
        simulateStreak(
            userId,
            streakWindow,
            request.op(),
            request.from(),
            request.to(),
            resetLongest,
            beforeResponse,
            storedLongest);

    List<BadgeRef> wouldBeGranted = List.of();
    if (sim.changed()) {
      wouldBeGranted =
          badges.findActiveByRuleTypeIn(List.of(BadgeRuleType.STREAK_DAYS), userId).stream()
              .filter(
                  b -> b.getThreshold() != null && sim.after().longest() >= b.getThreshold())
              .map(b -> new BadgeRef(b.getId(), b.getName()))
              .toList();
    }

    return new AdminStreakAdjustmentResponse(
        null, sim.changed(), sim.before(), sim.after(), null, wouldBeGranted, false, null);
  }

  @Transactional
  public AdminStreakAdjustmentResponse adjustStreak(
      UUID actorId, UUID userId, AdjustStreakRequest request, String ipAddress) {
    requireAdjustmentsEnabled();
    preventSelfAdjustment(actorId, userId);
    User user = requireUser(userId);
    boolean resetLongest = Boolean.TRUE.equals(request.resetLongest());
    StreakWindow streakWindow =
        validateStreakRequest(user, request.op(), request.from(), request.to(), resetLongest);
    String reason = AdminGameValidation.requireReason(request.reason());

    acquireAdvisoryLock("game:streak:" + userId);

    String hash =
        sha256(
            "STREAK|"
                + request.op().name()
                + "|"
                + userId
                + "|"
                + request.from()
                + "|"
                + request.to()
                + "|"
                + resetLongest
                + "|"
                + reason);
    Optional<GameAdjustment> existingOpt =
        gameAdjustments.findByActorIdAndClientRequestId(actorId, request.clientRequestId());
    if (existingOpt.isPresent()) {
      GameAdjustment existing = existingOpt.get();
      if (!Objects.equals(existing.getRequestHash(), hash)) {
        throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
      }
      return replayStreak(existing);
    }

    if (request.op() != StreakAdjustmentOp.CLEAR_OVERRIDES) {
      long outside = streakOverrides.countOutsideRange(userId, request.from(), request.to());
      long rangeDays = ChronoUnit.DAYS.between(request.from(), request.to()) + 1L;
      if (outside + rangeDays > MAX_OVERRIDES_PER_USER) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR,
            Map.of(
                "from",
                "total streak overrides per user must not exceed " + MAX_OVERRIDES_PER_USER));
      }
    }

    streaks.insertIfAbsent(userId);
    Streak lockedRow = streaks.findByUserIdForUpdate(userId).orElseThrow();
    StreakResponse beforeView = computeStreakResponse(lockedRow, streakWindow.today());

    StreakSimulation sim =
        simulateStreak(
            userId,
            streakWindow,
            request.op(),
            request.from(),
            request.to(),
            resetLongest,
            beforeView,
            lockedRow.getLongestStreak());

    if (!sim.changed()) {
      return new AdminStreakAdjustmentResponse(
          null, false, sim.before(), sim.after(), List.of(), null, false, null);
    }

    Set<UUID> beforeBadgeIds =
        userBadges.findByUserId(userId).stream()
            .map(ub -> ub.getBadge().getId())
            .collect(Collectors.toSet());

    GameAdjustment adjustment = new GameAdjustment();
    adjustment.setUserId(userId);
    adjustment.setActorId(actorId);
    adjustment.setKind(toAdjustmentKind(request.op()));
    adjustment.setDateFrom(request.from());
    adjustment.setDateTo(request.to());
    adjustment.setResetLongest(resetLongest);
    adjustment.setReason(reason);
    adjustment.setClientRequestId(request.clientRequestId());
    adjustment.setRequestHash(hash);
    adjustment.setBeforeState(streakStateMap(sim.before(), List.of()));
    adjustment.setAfterState(streakStateMap(sim.after(), List.of()));
    GameAdjustment saved = gameAdjustments.saveAndFlush(adjustment);

    if (request.op() == StreakAdjustmentOp.CLEAR_OVERRIDES) {
      streakOverrides.deleteInRange(userId, request.from(), request.to());
    } else {
      StreakOverrideKind overrideKind =
          request.op() == StreakAdjustmentOp.GRANT_DAYS
              ? StreakOverrideKind.GRANT
              : StreakOverrideKind.REVOKE;
      for (LocalDate d = request.from(); !d.isAfter(request.to()); d = d.plusDays(1)) {
        streakOverrides.upsert(userId, d, overrideKind.name(), saved.getId());
      }
    }

    streakService.recompute(userId, resetLongest);

    List<BadgeRef> granted =
        userBadges.findByUserId(userId).stream()
            .map(UserBadge::getBadge)
            .filter(b -> !beforeBadgeIds.contains(b.getId()))
            .map(b -> new BadgeRef(b.getId(), b.getName()))
            .toList();

    saved.setAfterState(streakStateMap(sim.after(), granted));
    gameAdjustments.saveAndFlush(saved);

    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("adjustmentId", saved.getId().toString());
    metadata.put("op", request.op().name());
    metadata.put("from", request.from().toString());
    metadata.put("to", request.to().toString());
    metadata.put("resetLongest", resetLongest);
    metadata.put("beforeCurrent", sim.before().current());
    metadata.put("afterCurrent", sim.after().current());
    metadata.put("beforeLongest", sim.before().longest());
    metadata.put("afterLongest", sim.after().longest());
    metadata.put(
        "badgesGranted", granted.stream().map(BadgeRef::name).toList());
    metadata.put("reason", reason);
    auditService.record(
        actorId,
        AdminAction.GAME_STREAK_ADJUSTED,
        TARGET_TYPE,
        userId,
        null,
        reason,
        metadata,
        ipAddress);

    return new AdminStreakAdjustmentResponse(
        saved.getId(),
        true,
        sim.before(),
        sim.after(),
        granted,
        null,
        false,
        saved.getCreatedAt());
  }

  private StreakSimulation simulateStreak(
      UUID userId,
      StreakWindow window,
      StreakAdjustmentOp op,
      LocalDate from,
      LocalDate to,
      boolean resetLongest,
      StreakResponse beforeResponse,
      int storedLongest) {
    Set<LocalDate> natural = effectiveDates.natural(userId, window.windowStart(), window.today());
    List<StreakDayOverride> currentOverrides =
        streakOverrides.findInRange(userId, window.windowStart(), window.today());
    Set<LocalDate> effectiveBefore = effectiveDates.applyOverrides(natural, currentOverrides);

    List<StreakDayOverride> simulatedOverrides =
        buildSimulatedOverrides(userId, currentOverrides, op, from, to);
    Set<LocalDate> effectiveAfter = effectiveDates.applyOverrides(natural, simulatedOverrides);

    StreakCalculator.Result calc =
        streakCalculator.calculate(
            effectiveAfter, window.today(), resetLongest ? 0 : storedLongest);

    StreakSnapshot beforeSnap =
        new StreakSnapshot(
            beforeResponse.currentStreak(),
            beforeResponse.longestStreak(),
            beforeResponse.lastCompletedDate());
    StreakSnapshot afterSnap =
        new StreakSnapshot(
            calc.currentStreak(), calc.longestStreak(), calc.lastCompletedDate());

    boolean changed =
        !effectiveBefore.equals(effectiveAfter)
            || beforeSnap.current() != afterSnap.current()
            || beforeSnap.longest() != afterSnap.longest()
            || !Objects.equals(beforeSnap.lastCompletedDate(), afterSnap.lastCompletedDate());
    return new StreakSimulation(changed, beforeSnap, afterSnap);
  }

  private static List<StreakDayOverride> buildSimulatedOverrides(
      UUID userId,
      List<StreakDayOverride> currentOverrides,
      StreakAdjustmentOp op,
      LocalDate from,
      LocalDate to) {
    Map<LocalDate, StreakDayOverride> byDate = new LinkedHashMap<>();
    for (StreakDayOverride existing : currentOverrides) {
      LocalDate d = existing.getId().getLocalDate();
      if (op == StreakAdjustmentOp.CLEAR_OVERRIDES && !d.isBefore(from) && !d.isAfter(to)) {
        continue;
      }
      byDate.put(d, existing);
    }
    if (op == StreakAdjustmentOp.GRANT_DAYS || op == StreakAdjustmentOp.REVOKE_DAYS) {
      StreakOverrideKind kind =
          op == StreakAdjustmentOp.GRANT_DAYS ? StreakOverrideKind.GRANT : StreakOverrideKind.REVOKE;
      for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
        StreakDayOverride simulated = new StreakDayOverride();
        simulated.setId(new StreakDayOverrideId(userId, d));
        simulated.setKind(kind);
        byDate.put(d, simulated);
      }
    }
    return new ArrayList<>(byDate.values());
  }

  private StreakWindow validateStreakRequest(
      User user, StreakAdjustmentOp op, LocalDate from, LocalDate to, boolean resetLongest) {
    if (from == null) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, Map.of("from", "must not be null"));
    }
    if (to == null) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, Map.of("to", "must not be null"));
    }
    if (from.isAfter(to)) {
      throw new BusinessException(ErrorCode.INVALID_TIME_RANGE);
    }
    if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_STREAK_DAYS_PER_ADJUSTMENT) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("to", "date range must not exceed " + MAX_STREAK_DAYS_PER_ADJUSTMENT + " days"));
    }
    LocalDate today = userDayResolver.today(user);
    LocalDate windowStart = today.minusDays(properties.streak().windowDays() - 1L);
    LocalDate accountCreatedDate = userDayResolver.resolve(user, user.getCreatedAt());

    if (to.isAfter(today)) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("to", "cannot adjust future dates"));
    }
    if (from.isBefore(windowStart)) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("from", "date must be within streak window starting " + windowStart));
    }
    if (from.isBefore(accountCreatedDate)) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("from", "date cannot be before user creation date " + accountCreatedDate));
    }
    if (resetLongest && op == StreakAdjustmentOp.GRANT_DAYS) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("resetLongest", "resetLongest is only allowed for REVOKE_DAYS or CLEAR_OVERRIDES"));
    }
    return new StreakWindow(today, windowStart);
  }

  private void requireAdjustmentsEnabled() {
    if (!properties.admin().adjustmentsEnabled()) {
      throw new BusinessException(ErrorCode.GAME_ADJUSTMENTS_DISABLED);
    }
  }

  private static void preventSelfAdjustment(UUID actorId, UUID userId) {
    if (Objects.equals(actorId, userId)) {
      throw new BusinessException(ErrorCode.SELF_ADJUSTMENT_NOT_ALLOWED);
    }
  }

  private User requireUser(UUID userId) {
    return users
        .findById(userId)
        .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
  }

  private void acquireAdvisoryLock(String lockKey) {
    entityManager
        .createNativeQuery(
            "SELECT 1 FROM (SELECT pg_advisory_xact_lock(hashtextextended(:lockKey, 0))) AS lock_acquired")
        .setParameter("lockKey", lockKey)
        .getSingleResult();
  }

  private long rawWeekPoints(UUID userId, WeekWindow week) {
    return pointTransactions
        .sumPoints(
            List.of(userId),
            week.startDate().atStartOfDay(week.zone()).toInstant(),
            week.endDate().atStartOfDay(week.zone()).toInstant())
        .stream()
        .map(PointSum::getPoints)
        .filter(Objects::nonNull)
        .findFirst()
        .orElse(0L);
  }

  private WeekWindow currentWeekWindow() {
    ZoneId zone = properties.leaderboard().zone();
    ZonedDateTime now = clock.instant().atZone(zone);
    LocalDate weekStart =
        now.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toLocalDate();
    return new WeekWindow(zone, weekStart, weekStart.plusWeeks(1));
  }

  private static StreakResponse computeStreakResponse(Streak streak, LocalDate today) {
    LocalDate last = streak.getLastCompletedDate();
    boolean todayCompleted = today.equals(last);
    boolean atRisk = today.minusDays(1).equals(last);
    int current = (atRisk || todayCompleted) ? streak.getCurrentStreak() : 0;
    return new StreakResponse(current, streak.getLongestStreak(), last, todayCompleted, atRisk);
  }

  private static GameAdjustmentKind toAdjustmentKind(StreakAdjustmentOp op) {
    return switch (op) {
      case GRANT_DAYS -> GameAdjustmentKind.STREAK_GRANT;
      case REVOKE_DAYS -> GameAdjustmentKind.STREAK_REVOKE;
      case CLEAR_OVERRIDES -> GameAdjustmentKind.STREAK_CLEAR;
    };
  }

  private static Map<String, Object> pointsStateMap(long allTime, long thisWeek) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("allTime", allTime);
    m.put("thisWeek", thisWeek);
    return m;
  }

  private static Map<String, Object> streakStateMap(
      StreakSnapshot snapshot, List<BadgeRef> badgesGranted) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("current", snapshot.current());
    m.put("longest", snapshot.longest());
    m.put(
        "lastCompletedDate",
        snapshot.lastCompletedDate() == null ? null : snapshot.lastCompletedDate().toString());
    if (badgesGranted != null && !badgesGranted.isEmpty()) {
      m.put(
          "badgesGranted",
          badgesGranted.stream()
              .map(b -> Map.of("id", b.id().toString(), "name", b.name()))
              .toList());
    }
    return m;
  }

  private static AdminPointsAdjustmentResponse replayPoints(GameAdjustment existing) {
    return new AdminPointsAdjustmentResponse(
        existing.getId(),
        existing.getKind(),
        existing.getPointsDelta(),
        toPointsSnapshot(existing.getBeforeState()),
        toPointsSnapshot(existing.getAfterState()),
        true,
        existing.getCreatedAt());
  }

  private static PointsSnapshot toPointsSnapshot(Map<String, Object> map) {
    long allTime = ((Number) map.getOrDefault("allTime", 0L)).longValue();
    long thisWeek = ((Number) map.getOrDefault("thisWeek", 0L)).longValue();
    return new PointsSnapshot(allTime, thisWeek);
  }

  @SuppressWarnings("unchecked")
  private static AdminStreakAdjustmentResponse replayStreak(GameAdjustment existing) {
    List<BadgeRef> granted = new ArrayList<>();
    Object rawBadges = existing.getAfterState().get("badgesGranted");
    if (rawBadges instanceof List<?> list) {
      for (Object item : list) {
        if (item instanceof Map<?, ?> m) {
          Object idVal = m.get("id");
          Object nameVal = m.get("name") != null ? m.get("name") : m.get("code");
          if (idVal != null && nameVal != null) {
            granted.add(new BadgeRef(UUID.fromString(idVal.toString()), nameVal.toString()));
          }
        }
      }
    }
    return new AdminStreakAdjustmentResponse(
        existing.getId(),
        true,
        toStreakSnapshot(existing.getBeforeState()),
        toStreakSnapshot(existing.getAfterState()),
        granted,
        null,
        true,
        existing.getCreatedAt());
  }

  private static StreakSnapshot toStreakSnapshot(Map<String, Object> map) {
    int current = ((Number) map.getOrDefault("current", 0)).intValue();
    int longest = ((Number) map.getOrDefault("longest", 0)).intValue();
    Object lastRaw = map.get("lastCompletedDate");
    LocalDate last = lastRaw == null ? null : LocalDate.parse(lastRaw.toString());
    return new StreakSnapshot(current, longest, last);
  }

  private static AdminAdjustmentHistoryItem toHistoryItem(GameAdjustment g) {
    return new AdminAdjustmentHistoryItem(
        g.getId(),
        g.getUserId(),
        g.getActorId(),
        g.getKind(),
        g.getPointsDelta(),
        g.getDateFrom(),
        g.getDateTo(),
        g.isResetLongest(),
        g.getReason(),
        g.getClientRequestId(),
        g.getBeforeState(),
        g.getAfterState(),
        g.getCreatedAt());
  }

  private static String sha256(String input) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }

  private record WeekWindow(ZoneId zone, LocalDate startDate, LocalDate endDate) {}

  private record StreakWindow(LocalDate today, LocalDate windowStart) {}

  private record StreakSimulation(
      boolean changed, StreakSnapshot before, StreakSnapshot after) {}
}
