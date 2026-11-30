package com.healthcare.kallo.service.game;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.response.game.AdminBadgeRecipientItem;
import com.healthcare.kallo.dto.response.game.AdminBadgeStatsResponse;
import com.healthcare.kallo.dto.response.game.AdminBadgeStatsResponse.LinkedChallengeItem;
import com.healthcare.kallo.dto.response.game.AdminChallengeParticipantItem;
import com.healthcare.kallo.dto.response.game.AdminChallengeStatsResponse;
import com.healthcare.kallo.dto.response.game.AdminChallengeStatsResponse.LinkedBadgeSummary;
import com.healthcare.kallo.dto.response.game.AdminGameDailyCount;
import com.healthcare.kallo.dto.response.game.AdminGameOverviewResponse;
import com.healthcare.kallo.dto.response.game.AdminGameOverviewResponse.BadgeSummary;
import com.healthcare.kallo.dto.response.game.AdminGameOverviewResponse.ChallengeSummary;
import com.healthcare.kallo.dto.response.game.AdminGameOverviewResponse.ParticipationSummary;
import com.healthcare.kallo.dto.response.game.AdminGameOverviewResponse.TopBadge;
import com.healthcare.kallo.dto.response.game.AdminGameOverviewResponse.TopChallenge;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.model.game.Badge;
import com.healthcare.kallo.model.game.Challenge;
import com.healthcare.kallo.model.game.UserBadge;
import com.healthcare.kallo.model.game.UserChallenge;
import com.healthcare.kallo.model.game.enums.ChallengeStatus;
import com.healthcare.kallo.model.game.enums.PointSource;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.food.IngredientSpecifications;
import com.healthcare.kallo.repository.game.BadgeRepository;
import com.healthcare.kallo.repository.game.ChallengeRepository;
import com.healthcare.kallo.repository.game.PointTransactionRepository;
import com.healthcare.kallo.repository.game.UserBadgeRepository;
import com.healthcare.kallo.repository.game.UserChallengeRepository;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import java.sql.Date;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminGameStatsService {
  private static final int TOP_LIMIT = 5;
  private static final Set<String> PARTICIPANT_SORTS = Set.of("joinedAt", "progress", "completedAt");

  private final BadgeRepository badges;
  private final ChallengeRepository challenges;
  private final UserBadgeRepository userBadges;
  private final UserChallengeRepository userChallenges;
  private final PointTransactionRepository points;
  private final UserRepository users;
  private final Clock clock;

  public AdminGameStatsService(
      BadgeRepository badges,
      ChallengeRepository challenges,
      UserBadgeRepository userBadges,
      UserChallengeRepository userChallenges,
      PointTransactionRepository points,
      UserRepository users,
      Clock clock) {
    this.badges = badges;
    this.challenges = challenges;
    this.userBadges = userBadges;
    this.userChallenges = userChallenges;
    this.points = points;
    this.users = users;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public AdminGameOverviewResponse getOverview(int days) {
    PeriodWindow window = resolvePeriod(days);

    BadgeSummary badgeSummary =
        new BadgeSummary(
            badges.count(),
            badges.countByActiveTrue(),
            userBadges.count(),
            userBadges.countByEarnedAtGreaterThanEqualAndEarnedAtLessThan(
                window.fromInstant(), window.toInstant()));

    ChallengeSummary challengeSummary =
        new ChallengeSummary(
            challenges.count(),
            challenges.countByActiveTrue(),
            challenges.countUpcoming(window.today()),
            challenges.countOngoing(window.today()),
            challenges.countEnded(window.today()));

    long participations = userChallenges.count();
    long active = userChallenges.countByStatus(ChallengeStatus.ACTIVE);
    long completed = userChallenges.countByStatus(ChallengeStatus.COMPLETED);
    long expired = userChallenges.countByStatus(ChallengeStatus.EXPIRED);
    ParticipationSummary participationSummary =
        new ParticipationSummary(
            userChallenges.countDistinctParticipantUsers(),
            participations,
            active,
            completed,
            expired,
            userChallenges.countPendingExpiry(window.today()),
            rate(completed, participations),
            rate(completed, completed + expired));

    List<TopBadge> topBadges =
        userBadges.findTopBadges(PageRequest.of(0, TOP_LIMIT)).stream()
            .map(
                row ->
                    new TopBadge(
                        (UUID) row[0],
                        (String) row[1],
                        (String) row[2],
                        ((Number) row[3]).longValue()))
            .toList();

    List<TopChallenge> topChallenges =
        userChallenges.findTopChallenges(PageRequest.of(0, TOP_LIMIT)).stream()
            .map(
                row -> {
                  long count = ((Number) row[2]).longValue();
                  long comp = row[3] == null ? 0L : ((Number) row[3]).longValue();
                  return new TopChallenge(
                      (UUID) row[0], (String) row[1], count, rate(comp, count));
                })
            .toList();

    List<AdminGameDailyCount> badgeAwardsByDay =
        buildDailySeries(
            window.startDate(),
            window.today(),
            userBadges.countAwardsByDay(window.fromInstant(), window.toInstant()));

    return new AdminGameOverviewResponse(
        window.asOf(),
        badgeSummary,
        challengeSummary,
        participationSummary,
        topBadges,
        topChallenges,
        badgeAwardsByDay);
  }

  @Transactional(readOnly = true)
  public AdminBadgeStatsResponse getBadgeStats(UUID badgeId, int days) {
    if (!badges.existsById(badgeId)) {
      throw new BusinessException(ErrorCode.BADGE_NOT_FOUND);
    }
    PeriodWindow window = resolvePeriod(days);

    long earnedCount = userBadges.countByBadgeId(badgeId);
    long earnedInPeriod =
        userBadges.countByBadgeIdAndEarnedAtGreaterThanEqualAndEarnedAtLessThan(
            badgeId, window.fromInstant(), window.toInstant());
    long activeUsers = users.countByStatus(UserStatus.ACTIVE);
    long activeHolders = userBadges.countByBadgeIdAndUserStatus(badgeId, UserStatus.ACTIVE);
    double holderRate = activeUsers == 0 ? 0.0 : round4((double) activeHolders / activeUsers);

    Instant firstEarnedAt = userBadges.findFirstEarnedAtByBadgeId(badgeId).orElse(null);
    Instant lastEarnedAt = userBadges.findLastEarnedAtByBadgeId(badgeId).orElse(null);
    long pointsAwarded = points.sumBySource(PointSource.BADGE, badgeId);

    List<AdminGameDailyCount> earnedByDay =
        buildDailySeries(
            window.startDate(),
            window.today(),
            userBadges.countAwardsByDayForBadge(badgeId, window.fromInstant(), window.toInstant()));

    List<LinkedChallengeItem> linkedChallenges =
        challenges.findByBadgeIdOrderByEndDateDescIdAsc(badgeId).stream()
            .map(c -> new LinkedChallengeItem(c.getId(), c.getTitle()))
            .toList();

    return new AdminBadgeStatsResponse(
        badgeId,
        window.asOf(),
        earnedCount,
        earnedInPeriod,
        activeUsers,
        holderRate,
        firstEarnedAt,
        lastEarnedAt,
        pointsAwarded,
        earnedByDay,
        linkedChallenges);
  }

  @Transactional(readOnly = true)
  public PageResponse<AdminBadgeRecipientItem> listBadgeRecipients(
      UUID badgeId, String q, LocalDate from, LocalDate to, int page, int size) {
    if (!badges.existsById(badgeId)) {
      throw new BusinessException(ErrorCode.BADGE_NOT_FOUND);
    }
    AdminGameValidation.validatePage(page, size);
    if (q != null && q.trim().length() > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    if (from != null && to != null && from.isAfter(to)) {
      throw new BusinessException(ErrorCode.INVALID_TIME_RANGE);
    }

    Instant fromInstant =
        from == null ? null : from.atStartOfDay(AdminGameValidation.ADMIN_ZONE).toInstant();
    Instant toInstant =
        to == null
            ? null
            : to.plusDays(1).atStartOfDay(AdminGameValidation.ADMIN_ZONE).toInstant();

    Specification<UserBadge> spec =
        (root, query, cb) -> {
          List<Predicate> predicates = new ArrayList<>();
          predicates.add(cb.equal(root.get("badge").get("id"), badgeId));
          if (q != null && !q.isBlank()) {
            Join<UserBadge, User> userJoin = root.join("user");
            String pattern =
                "%" + IngredientSpecifications.escapeLike(q.trim().toLowerCase(Locale.ROOT)) + "%";
            predicates.add(
                cb.or(
                    cb.like(cb.lower(userJoin.get("email")), pattern, '\\'),
                    cb.like(cb.lower(userJoin.get("displayName")), pattern, '\\')));
          }
          if (fromInstant != null) {
            predicates.add(cb.greaterThanOrEqualTo(root.get("earnedAt"), fromInstant));
          }
          if (toInstant != null) {
            predicates.add(cb.lessThan(root.get("earnedAt"), toInstant));
          }
          return cb.and(predicates.toArray(Predicate[]::new));
        };

    Page<UserBadge> result =
        userBadges.findAll(
            spec,
            PageRequest.of(
                page, size, Sort.by(Sort.Order.desc("earnedAt"), Sort.Order.desc("id"))));

    return AdminGameValidation.toPageResponse(
        result.map(
            ub ->
                new AdminBadgeRecipientItem(
                    ub.getUser().getId(),
                    ub.getUser().getDisplayName(),
                    ub.getUser().getEmail(),
                    ub.getEarnedAt())));
  }

  @Transactional(readOnly = true)
  public AdminChallengeStatsResponse getChallengeStats(UUID challengeId, int days) {
    Challenge challenge =
        challenges
            .findById(challengeId)
            .orElseThrow(() -> new BusinessException(ErrorCode.CHALLENGE_NOT_FOUND));
    PeriodWindow window = resolvePeriod(days);

    Map<ChallengeStatus, Long> byStatus = new EnumMap<>(ChallengeStatus.class);
    byStatus.put(ChallengeStatus.ACTIVE, 0L);
    byStatus.put(ChallengeStatus.COMPLETED, 0L);
    byStatus.put(ChallengeStatus.EXPIRED, 0L);

    for (Object[] row : userChallenges.countByStatusForChallenge(challengeId)) {
      byStatus.put((ChallengeStatus) row[0], ((Number) row[1]).longValue());
    }

    long active = byStatus.get(ChallengeStatus.ACTIVE);
    long completed = byStatus.get(ChallengeStatus.COMPLETED);
    long expired = byStatus.get(ChallengeStatus.EXPIRED);
    long participants = active + completed + expired;
    long pendingExpiry = challenge.getEndDate().isBefore(window.today()) ? active : 0L;

    Double avgHours = userChallenges.findAvgHoursToComplete(challengeId);
    if (avgHours != null) {
      avgHours = Math.round(avgHours * 100.0) / 100.0;
    }

    Map<String, Long> buckets = computeBuckets(
        userChallenges.findActiveProgressForChallenge(challengeId), challenge.getTargetValue());

    List<AdminGameDailyCount> joinsByDay =
        buildDailySeries(
            window.startDate(),
            window.today(),
            userChallenges.countJoinsByDay(
                challengeId, window.fromInstant(), window.toInstant()));
    List<AdminGameDailyCount> completionsByDay =
        buildDailySeries(
            window.startDate(),
            window.today(),
            userChallenges.countCompletionsByDay(
                challengeId, window.fromInstant(), window.toInstant()));

    long pointsAwarded = points.sumBySource(PointSource.CHALLENGE, challengeId);
    LinkedBadgeSummary linkedBadge = null;
    Badge b = challenge.getBadge();
    if (b != null) {
      linkedBadge =
          new LinkedBadgeSummary(b.getId(), b.getCode(), userBadges.countByBadgeId(b.getId()));
    }

    return new AdminChallengeStatsResponse(
        challengeId,
        window.asOf(),
        AdminGameValidation.challengeState(
            challenge.getStartDate(), challenge.getEndDate(), window.today()),
        participants,
        byStatus,
        pendingExpiry,
        rate(completed, participants),
        rate(completed, completed + expired),
        avgHours,
        buckets,
        joinsByDay,
        completionsByDay,
        pointsAwarded,
        linkedBadge);
  }

  @Transactional(readOnly = true)
  public PageResponse<AdminChallengeParticipantItem> listChallengeParticipants(
      UUID challengeId,
      ChallengeStatus status,
      String q,
      String sort,
      int page,
      int size) {
    if (!challenges.existsById(challengeId)) {
      throw new BusinessException(ErrorCode.CHALLENGE_NOT_FOUND);
    }
    AdminGameValidation.validatePage(page, size);
    if (q != null && q.trim().length() > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }

    Sort parsedSort =
        AdminGameValidation.parseSort(
            sort, PARTICIPANT_SORTS, "joinedAt", Sort.Direction.DESC, "id");

    Specification<UserChallenge> spec =
        (root, query, cb) -> {
          List<Predicate> predicates = new ArrayList<>();
          predicates.add(cb.equal(root.get("challenge").get("id"), challengeId));
          if (status != null) {
            predicates.add(cb.equal(root.get("status"), status));
          }
          if (q != null && !q.isBlank()) {
            Join<UserChallenge, User> userJoin = root.join("user");
            String pattern =
                "%" + IngredientSpecifications.escapeLike(q.trim().toLowerCase(Locale.ROOT)) + "%";
            predicates.add(
                cb.or(
                    cb.like(cb.lower(userJoin.get("email")), pattern, '\\'),
                    cb.like(cb.lower(userJoin.get("displayName")), pattern, '\\')));
          }
          return cb.and(predicates.toArray(Predicate[]::new));
        };

    Page<UserChallenge> result =
        userChallenges.findAll(spec, PageRequest.of(page, size, parsedSort));

    return AdminGameValidation.toPageResponse(
        result.map(
            uc ->
                new AdminChallengeParticipantItem(
                    uc.getUser().getId(),
                    uc.getUser().getDisplayName(),
                    uc.getUser().getEmail(),
                    uc.getStatus(),
                    uc.getProgress(),
                    uc.getJoinedAt(),
                    uc.getJoinedLocalDate(),
                    uc.getCompletedAt())));
  }

  private PeriodWindow resolvePeriod(int days) {
    if (days < 1 || days > 365) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    Instant asOf = clock.instant();
    LocalDate today = asOf.atZone(AdminGameValidation.ADMIN_ZONE).toLocalDate();
    LocalDate startDate = today.minusDays(days - 1L);
    Instant fromInstant = startDate.atStartOfDay(AdminGameValidation.ADMIN_ZONE).toInstant();
    Instant toInstant = today.plusDays(1).atStartOfDay(AdminGameValidation.ADMIN_ZONE).toInstant();
    return new PeriodWindow(asOf, today, startDate, fromInstant, toInstant);
  }

  private static List<AdminGameDailyCount> buildDailySeries(
      LocalDate startDate, LocalDate endDate, List<Object[]> rawRows) {
    Map<LocalDate, Long> counts = new HashMap<>();
    for (Object[] row : rawRows) {
      LocalDate date = toLocalDate(row[0]);
      counts.put(date, ((Number) row[1]).longValue());
    }
    List<AdminGameDailyCount> series = new ArrayList<>();
    for (LocalDate d = startDate; !d.isAfter(endDate); d = d.plusDays(1)) {
      series.add(new AdminGameDailyCount(d, counts.getOrDefault(d, 0L)));
    }
    return series;
  }

  private static LocalDate toLocalDate(Object value) {
    if (value instanceof LocalDate localDate) {
      return localDate;
    }
    if (value instanceof Date sqlDate) {
      return sqlDate.toLocalDate();
    }
    return LocalDate.parse(value.toString());
  }

  private static Map<String, Long> computeBuckets(List<Integer> progresses, int targetValue) {
    Map<String, Long> buckets = new LinkedHashMap<>();
    buckets.put("0", 0L);
    buckets.put("1-24", 0L);
    buckets.put("25-49", 0L);
    buckets.put("50-74", 0L);
    buckets.put("75-99", 0L);
    if (targetValue <= 0 || progresses.isEmpty()) {
      return buckets;
    }
    for (int progress : progresses) {
      int clamped = Math.max(0, Math.min(progress, targetValue));
      if (clamped == 0) {
        buckets.merge("0", 1L, Long::sum);
        continue;
      }
      int pct = (int) Math.floor((clamped * 100.0) / targetValue);
      if (pct < 25) {
        buckets.merge("1-24", 1L, Long::sum);
      } else if (pct < 50) {
        buckets.merge("25-49", 1L, Long::sum);
      } else if (pct < 75) {
        buckets.merge("50-74", 1L, Long::sum);
      } else {
        buckets.merge("75-99", 1L, Long::sum);
      }
    }
    return buckets;
  }

  private static double rate(long numerator, long denominator) {
    return denominator <= 0 ? 0.0 : round4((double) numerator / denominator);
  }

  private static double round4(double value) {
    return Math.round(value * 10_000.0) / 10_000.0;
  }

  private record PeriodWindow(
      Instant asOf, LocalDate today, LocalDate startDate, Instant fromInstant, Instant toInstant) {}
}
