package com.healthcare.kallo.repository.game;

import com.healthcare.kallo.model.game.Challenge;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChallengeRepository
    extends JpaRepository<Challenge, UUID>, JpaSpecificationExecutor<Challenge> {
  @Query("""
      select c from Challenge c
      left join fetch c.badge
      where c.active = true and c.startDate <= :date and c.endDate >= :date
      order by c.endDate asc, c.id asc
      """)
  List<Challenge> findJoinable(@Param("date") LocalDate date);

  @Query("""
      select c from Challenge c
      left join fetch c.badge
      where c.active = true
      order by c.endDate asc, c.id asc
      """)
  List<Challenge> findActive();

  List<Challenge> findByBadgeIdOrderByEndDateDescIdAsc(UUID badgeId);

  @Query("""
      select c from Challenge c
      where c.badge.id = :badgeId and c.active = true and c.endDate >= :today
      order by c.endDate asc, c.id asc
      """)
  List<Challenge> findActiveLinkedToBadge(@Param("badgeId") UUID badgeId, @Param("today") LocalDate today);

  @Query("""
      select c.badge.id, count(c) from Challenge c
      where c.badge.id in :badgeIds
      group by c.badge.id
      """)
  List<Object[]> countLinkedByBadgeIds(@Param("badgeIds") Collection<UUID> badgeIds);

  long countByBadgeId(UUID badgeId);

  long countByActiveTrue();

  @Query("select count(c) from Challenge c where c.startDate > :today")
  long countUpcoming(@Param("today") LocalDate today);

  @Query("select count(c) from Challenge c where c.startDate <= :today and c.endDate >= :today")
  long countOngoing(@Param("today") LocalDate today);

  @Query("select count(c) from Challenge c where c.endDate < :today")
  long countEnded(@Param("today") LocalDate today);
}
