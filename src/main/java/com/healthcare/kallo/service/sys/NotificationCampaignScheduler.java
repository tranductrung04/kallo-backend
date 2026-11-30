package com.healthcare.kallo.service.sys;

import com.healthcare.kallo.model.sys.NotificationCampaign;
import com.healthcare.kallo.model.sys.enums.NotificationCampaignStatus;
import com.healthcare.kallo.repository.sys.NotificationCampaignRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class NotificationCampaignScheduler {
  private static final Logger log = LoggerFactory.getLogger(NotificationCampaignScheduler.class);
  private static final int DUE_BATCH = 20;

  private final NotificationCampaignRepository campaigns;
  private final NotificationCampaignDispatcher dispatcher;
  private final Clock clock;

  public NotificationCampaignScheduler(
      NotificationCampaignRepository campaigns,
      NotificationCampaignDispatcher dispatcher,
      Clock clock) {
    this.campaigns = campaigns;
    this.dispatcher = dispatcher;
    this.clock = clock;
  }

  @Scheduled(fixedDelayString = "${app.notification.admin.scheduler-interval:15s}")
  public int processDueCampaigns() {
    List<NotificationCampaign> due =
        campaigns.findByStatusAndScheduledAtLessThanEqualOrderByScheduledAtAscIdAsc(
            NotificationCampaignStatus.SCHEDULED, Instant.now(clock), PageRequest.of(0, DUE_BATCH));
    int dispatched = 0;
    for (NotificationCampaign campaign : due) {
      try {
        if (dispatcher.claimAndDispatch(
            campaign.getId(), List.of(NotificationCampaignStatus.SCHEDULED))) {
          dispatched++;
        }
      } catch (RuntimeException ex) {
        log.error("Failed processing scheduled campaign {}", campaign.getId(), ex);
      }
    }
    return dispatched;
  }
}
