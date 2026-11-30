package com.healthcare.kallo.repository.game;

import com.healthcare.kallo.model.game.UserChallenge;
import com.healthcare.kallo.model.game.enums.ChallengeStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserChallengeRepository
    extends JpaRepository<UserChallenge, UUID>, JpaSpecificationExecutor<UserChallenge> {
  @Override
  @EntityGraph(attributePaths = "user")
  Page<UserChallenge> findAll(Specification<UserChallenge> spec, Pageable pageable);

  Optional<UserChallenge> findByUserIdAndChallengeId(UUID userId, UUID challengeId);

  long countByUserIdAndStatus(UUID userId, ChallengeStatus status);

  @Query("""
      select uc from UserChallenge uc
      join fetch uc.challenge c
      left join fetch c.badge
      where uc.user.id = :userId and uc.status = :status
      """)
  List<UserChallenge> findByUserIdAndStatus(@Param("userId") UUID userId,
      @Param("status") ChallengeStatus status);

  @Query("""
      select uc from UserChallenge uc
      join fetch uc.user
      join fetch uc.challenge c
      left join fetch c.badge
      where uc.status = :status and c.active = true
      order by uc.id
      """)
  List<UserChallenge> findByStatusWithChallenge(@Param("status") ChallengeStatus status,
      org.springframework.data.domain.Pageable pageable);

  @Query("""
      select uc from UserChallenge uc
      join fetch uc.user
      join fetch uc.challenge c
      left join fetch c.badge
      where uc.status = :status and c.active = true and uc.id > :after
      order by uc.id
      """)
  List<UserChallenge> findByStatusWithChallengeAfter(@Param("status") ChallengeStatus status,
      @Param("after") UUID after, org.springframework.data.domain.Pageable pageable);

  boolean existsByChallengeId(UUID challengeId);

  long countByChallengeId(UUID challengeId);

  long countByChallengeIdAndStatus(UUID challengeId, ChallengeStatus status);

  @Query("""
      select uc.challenge.id,
             count(uc),
             sum(case when uc.status = com.healthcare.kallo.model.game.enums.ChallengeStatus.COMPLETED then 1 else 0 end)
      from UserChallenge uc
      where uc.challenge.id in :challengeIds
      group by uc.challenge.id
      """)
  List<Object[]> countParticipationStatsByChallengeIds(
      @Param("challengeIds") java.util.Collection<UUID> challengeIds);

  @Query("select min(uc.joinedLocalDate) from UserChallenge uc where uc.challenge.id = :challengeId")
  Optional<LocalDate> findEarliestJoinedLocalDate(@Param("challengeId") UUID challengeId);

  @Query("select count(distinct uc.user.id) from UserChallenge uc")
  long countDistinctParticipantUsers();

  long countByStatus(ChallengeStatus status);

  @Query("""
      select count(uc) from UserChallenge uc
      where uc.status = com.healthcare.kallo.model.game.enums.ChallengeStatus.ACTIVE
        and uc.challenge.endDate < :today
      """)
  long countPendingExpiry(@Param("today") LocalDate today);

  @Query("""
      select c.id, c.title, count(uc),
             sum(case when uc.status = com.healthcare.kallo.model.game.enums.ChallengeStatus.COMPLETED then 1 else 0 end)
      from UserChallenge uc join uc.challenge c
      group by c.id, c.title
      order by count(uc) desc, c.title asc
      """)
  List<Object[]> findTopChallenges(Pageable pageable);

  @Query("select uc.status, count(uc) from UserChallenge uc where uc.challenge.id = :challengeId group by uc.status")
  List<Object[]> countByStatusForChallenge(@Param("challengeId") UUID challengeId);

  @Query("""
      select uc.progress from UserChallenge uc
      where uc.challenge.id = :challengeId
        and uc.status = com.healthcare.kallo.model.game.enums.ChallengeStatus.ACTIVE
      """)
  List<Integer> findActiveProgressForChallenge(@Param("challengeId") UUID challengeId);

  @Query(value = """
      SELECT AVG(EXTRACT(EPOCH FROM (completed_at - joined_at)) / 3600.0)
      FROM user_challenges
      WHERE challenge_id = :challengeId
        AND status = 'COMPLETED'
        AND completed_at IS NOT NULL
      """, nativeQuery = true)
  Double findAvgHoursToComplete(@Param("challengeId") UUID challengeId);

  @Query(value = """
      SELECT (joined_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS d, count(*) AS cnt
      FROM user_challenges
      WHERE challenge_id = :challengeId AND joined_at >= :from AND joined_at < :to
      GROUP BY d
      ORDER BY d ASC
      """, nativeQuery = true)
  List<Object[]> countJoinsByDay(
      @Param("challengeId") UUID challengeId, @Param("from") Instant from, @Param("to") Instant to);

  @Query(value = """
      SELECT (completed_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS d, count(*) AS cnt
      FROM user_challenges
      WHERE challenge_id = :challengeId AND status = 'COMPLETED'
        AND completed_at IS NOT NULL AND completed_at >= :from AND completed_at < :to
      GROUP BY d
      ORDER BY d ASC
      """, nativeQuery = true)
  List<Object[]> countCompletionsByDay(
      @Param("challengeId") UUID challengeId, @Param("from") Instant from, @Param("to") Instant to);

  @Query("""
      select uc from UserChallenge uc
      join fetch uc.challenge c
      left join fetch c.badge
      where uc.user.id = :userId and uc.status = :status
        and uc.joinedLocalDate <= :date
        and uc.challenge.startDate <= :date and uc.challenge.endDate >= :date
      """)
  List<UserChallenge> findActiveForDate(@Param("userId") UUID userId,
      @Param("date") LocalDate date, @Param("status") ChallengeStatus status);

  @Query("""
      select uc.id from UserChallenge uc
      where uc.status = :status and uc.challenge.endDate < :date
      order by uc.id
      """)
  List<UUID> findExpiredIds(@Param("status") ChallengeStatus status,
      @Param("date") LocalDate date, Pageable pageable);

  @Query("""
      select uc.id from UserChallenge uc
      where uc.status = :status and uc.challenge.endDate < :date and uc.id > :after
      order by uc.id
      """)
  List<UUID> findExpiredIdsAfter(@Param("status") ChallengeStatus status,
      @Param("date") LocalDate date, @Param("after") UUID after, Pageable pageable);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("""
      update UserChallenge uc
      set uc.progress = :progress, uc.status = :completed, uc.completedAt = :completedAt
      where uc.id = :id and uc.status = :active
      """)
  int completeIfActive(@Param("id") UUID id, @Param("progress") int progress,
      @Param("active") ChallengeStatus active, @Param("completed") ChallengeStatus completed,
      @Param("completedAt") Instant completedAt);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("""
      update UserChallenge uc
      set uc.status = :expired
      where uc.id = :id and uc.status = :active
      """)
  int expireIfActive(@Param("id") UUID id, @Param("active") ChallengeStatus active,
      @Param("expired") ChallengeStatus expired);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select uc from UserChallenge uc join fetch uc.challenge c left join fetch c.badge where uc.id = :id")
  Optional<UserChallenge> findByIdForUpdate(@Param("id") UUID id);
}
