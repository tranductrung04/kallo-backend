package com.healthcare.kallo.repository.game;

import com.healthcare.kallo.model.game.StreakDayOverride;
import com.healthcare.kallo.model.game.StreakDayOverrideId;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StreakDayOverrideRepository extends JpaRepository<StreakDayOverride, StreakDayOverrideId> {
  @Query("""
      select o from StreakDayOverride o
      where o.id.userId = :userId
        and o.id.localDate >= :from
        and o.id.localDate <= :to
      order by o.id.localDate asc
      """)
  List<StreakDayOverride> findInRange(
      @Param("userId") UUID userId, @Param("from") LocalDate from, @Param("to") LocalDate to);

  long countByIdUserId(UUID userId);

  @Query("""
      select count(o) from StreakDayOverride o
      where o.id.userId = :userId
        and (o.id.localDate < :from or o.id.localDate > :to)
      """)
  long countOutsideRange(
      @Param("userId") UUID userId, @Param("from") LocalDate from, @Param("to") LocalDate to);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query(value = """
      INSERT INTO streak_day_overrides (user_id, local_date, kind, adjustment_id, created_at)
      VALUES (:userId, :localDate, :kind, :adjustmentId, now())
      ON CONFLICT (user_id, local_date) DO UPDATE SET
        kind = EXCLUDED.kind,
        adjustment_id = EXCLUDED.adjustment_id,
        created_at = now()
      """, nativeQuery = true)
  int upsert(
      @Param("userId") UUID userId,
      @Param("localDate") LocalDate localDate,
      @Param("kind") String kind,
      @Param("adjustmentId") UUID adjustmentId);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("""
      delete from StreakDayOverride o
      where o.id.userId = :userId
        and o.id.localDate >= :from
        and o.id.localDate <= :to
      """)
  int deleteInRange(
      @Param("userId") UUID userId, @Param("from") LocalDate from, @Param("to") LocalDate to);
}
