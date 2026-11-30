package com.healthcare.kallo.repository.game;

import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.model.game.UserBadge;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface UserBadgeRepository
    extends JpaRepository<UserBadge, UUID>, JpaSpecificationExecutor<UserBadge> {
  @Override
  @EntityGraph(attributePaths = "user")
  Page<UserBadge> findAll(Specification<UserBadge> spec, Pageable pageable);

  long countByUserId(UUID userId);

  long countByBadgeId(UUID badgeId);

  long countByBadgeIdAndUserStatus(UUID badgeId, UserStatus status);

  long countByEarnedAtGreaterThanEqualAndEarnedAtLessThan(Instant from, Instant to);

  long countByBadgeIdAndEarnedAtGreaterThanEqualAndEarnedAtLessThan(
      UUID badgeId, Instant from, Instant to);

  @Query("select min(ub.earnedAt) from UserBadge ub where ub.badge.id = :badgeId")
  Optional<Instant> findFirstEarnedAtByBadgeId(@Param("badgeId") UUID badgeId);

  @Query("select max(ub.earnedAt) from UserBadge ub where ub.badge.id = :badgeId")
  Optional<Instant> findLastEarnedAtByBadgeId(@Param("badgeId") UUID badgeId);

  @Query("""
      select ub.badge.id, b.code, b.name, count(ub)
      from UserBadge ub join ub.badge b
      group by ub.badge.id, b.code, b.name
      order by count(ub) desc, b.code asc
      """)
  List<Object[]> findTopBadges(Pageable pageable);

  @Query(value = """
      SELECT (earned_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS d, count(*) AS cnt
      FROM user_badges
      WHERE earned_at >= :from AND earned_at < :to
      GROUP BY d
      ORDER BY d ASC
      """, nativeQuery = true)
  List<Object[]> countAwardsByDay(@Param("from") Instant from, @Param("to") Instant to);

  @Query(value = """
      SELECT (earned_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS d, count(*) AS cnt
      FROM user_badges
      WHERE badge_id = :badgeId AND earned_at >= :from AND earned_at < :to
      GROUP BY d
      ORDER BY d ASC
      """, nativeQuery = true)
  List<Object[]> countAwardsByDayForBadge(
      @Param("badgeId") UUID badgeId, @Param("from") Instant from, @Param("to") Instant to);

  @Query("""
      select ub.badge.id, count(ub) from UserBadge ub
      where ub.badge.id in :badgeIds
      group by ub.badge.id
      """)
  List<Object[]> countEarnedByBadgeIds(@Param("badgeIds") Collection<UUID> badgeIds);

  @Query("""
      select ub from UserBadge ub
      join fetch ub.badge
      where ub.user.id = :userId
      order by ub.earnedAt desc, ub.id desc
      """)
  List<UserBadge> findByUserId(@Param("userId") UUID userId);

  boolean existsByUserIdAndBadgeId(UUID userId, UUID badgeId);

  @Modifying
  @Transactional
  @Query(value = """
      INSERT INTO user_badges (user_id, badge_id, earned_at)
      VALUES (:userId, :badgeId, now())
      ON CONFLICT (user_id, badge_id) DO NOTHING
      """, nativeQuery = true)
  int insertIfAbsent(@Param("userId") UUID userId, @Param("badgeId") UUID badgeId);
}
