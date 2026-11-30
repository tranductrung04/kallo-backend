package com.healthcare.kallo.repository.sys;

import com.healthcare.kallo.model.sys.NotificationCampaign;
import com.healthcare.kallo.model.sys.enums.NotificationCampaignStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationCampaignRepository
    extends JpaRepository<NotificationCampaign, UUID>,
        JpaSpecificationExecutor<NotificationCampaign> {
  Optional<NotificationCampaign> findByCreatedByAndClientRequestId(
      UUID createdBy, UUID clientRequestId);

  List<NotificationCampaign> findByStatusAndScheduledAtLessThanEqualOrderByScheduledAtAscIdAsc(
      NotificationCampaignStatus status, Instant now, Pageable pageable);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("""
      update NotificationCampaign c
      set c.status = com.healthcare.kallo.model.sys.enums.NotificationCampaignStatus.PROCESSING,
          c.startedAt = :startedAt,
          c.version = c.version + 1,
          c.updatedAt = :startedAt
      where c.id = :id and c.status in :allowedStatuses
      """)
  int claimForProcessing(
      @Param("id") UUID id,
      @Param("allowedStatuses") Collection<NotificationCampaignStatus> allowedStatuses,
      @Param("startedAt") Instant startedAt);
}
