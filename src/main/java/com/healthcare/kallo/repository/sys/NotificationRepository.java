package com.healthcare.kallo.repository.sys;

import com.healthcare.kallo.model.sys.Notification;
import com.healthcare.kallo.model.sys.enums.NotificationType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {
  @Query("""
      select n from Notification n
      where n.userId = :userId and n.deletedAt is null
        and (:unreadOnly = false or n.read = false)
      order by n.createdAt desc, n.id desc
      """)
  List<Notification> findFirstPage(
      @Param("userId") UUID userId,
      @Param("unreadOnly") boolean unreadOnly,
      org.springframework.data.domain.Pageable pageable);

  @Query("""
      select n from Notification n
      where n.userId = :userId and n.deletedAt is null
        and (:unreadOnly = false or n.read = false)
        and (n.createdAt < :beforeCreated
             or (n.createdAt = :beforeCreated and n.id < :beforeId))
      order by n.createdAt desc, n.id desc
      """)
  List<Notification> findPageAfter(
      @Param("userId") UUID userId,
      @Param("unreadOnly") boolean unreadOnly,
      @Param("beforeCreated") Instant beforeCreated,
      @Param("beforeId") UUID beforeId,
      org.springframework.data.domain.Pageable pageable);

  long countByUserIdAndReadFalseAndDeletedAtIsNull(UUID userId);

  @Query("""
      select count(n) from Notification n
      where n.userId = :userId and n.type in :types
        and n.createdAt >= :from and n.createdAt < :to
      """)
  long countByUserIdAndTypesAndCreatedAtBetween(
      @Param("userId") UUID userId,
      @Param("types") Collection<NotificationType> types,
      @Param("from") Instant from,
      @Param("to") Instant to);

  @Modifying
  @Query("""
      update Notification n set n.read = true, n.readAt = coalesce(n.readAt, :readAt)
      where n.userId = :userId and n.deletedAt is null and n.read = false
      """)
  int markAllRead(@Param("userId") UUID userId, @Param("readAt") Instant readAt);

  @Modifying
  @Query("""
      update Notification n set n.read = true, n.readAt = :readAt
      where n.id = :id and n.userId = :userId and n.deletedAt is null
      """)
  int markRead(@Param("id") UUID id, @Param("userId") UUID userId, @Param("readAt") Instant readAt);

  @Modifying
  @Query("""
      update Notification n set n.deletedAt = :deletedAt
      where n.id = :id and n.userId = :userId and n.deletedAt is null
      """)
  int softDelete(@Param("id") UUID id, @Param("userId") UUID userId, @Param("deletedAt") Instant deletedAt);

  @Modifying
  @org.springframework.transaction.annotation.Transactional
  @Query("update Notification n set n.pushedAt = :pushedAt where n.id = :id")
  int markPushed(@Param("id") UUID id, @Param("pushedAt") Instant pushedAt);

  @Modifying
  @Query("delete from Notification n where n.createdAt < :cutoff")
  int deleteCreatedBefore(@Param("cutoff") Instant cutoff);

  @Query("""
      select count(n),
             sum(case when n.pushedAt is not null then 1 else 0 end),
             sum(case when n.read = true then 1 else 0 end),
             sum(case when n.deletedAt is not null then 1 else 0 end)
      from Notification n
      where n.dedupeKey = :dedupeKey
      """)
  List<Object[]> summarizeCampaignDelivery(@Param("dedupeKey") String dedupeKey);
}
