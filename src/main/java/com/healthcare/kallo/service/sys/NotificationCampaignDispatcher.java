package com.healthcare.kallo.service.sys;

import com.healthcare.kallo.config.AdminNotificationProperties;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.sys.DeviceToken;
import com.healthcare.kallo.model.sys.NotificationCampaign;
import com.healthcare.kallo.model.sys.NotificationSettings;
import com.healthcare.kallo.model.sys.enums.NotificationCampaignStatus;
import com.healthcare.kallo.model.sys.enums.NotificationType;
import com.healthcare.kallo.repository.sys.DeviceTokenRepository;
import com.healthcare.kallo.repository.sys.NotificationCampaignRepository;
import com.healthcare.kallo.repository.sys.NotificationSettingsRepository;
import com.healthcare.kallo.service.sys.AdminNotificationSupport.NormalizedAudience;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@Service
public class NotificationCampaignDispatcher {
  private static final Logger log = LoggerFactory.getLogger(NotificationCampaignDispatcher.class);

  private final NotificationCampaignRepository campaigns;
  private final AdminNotificationAudienceService audienceService;
  private final NotificationSettingsRepository settingsRepository;
  private final DeviceTokenRepository deviceTokens;
  private final NotificationPolicy policy;
  private final NotificationPublisher publisher;
  private final PushDispatcher pushDispatcher;
  private final AdminNotificationProperties adminProperties;
  private final ObjectMapper objectMapper;
  private final EntityManager entityManager;
  private final Clock clock;
  private final TransactionTemplate txTemplate;

  public NotificationCampaignDispatcher(
      NotificationCampaignRepository campaigns,
      AdminNotificationAudienceService audienceService,
      NotificationSettingsRepository settingsRepository,
      DeviceTokenRepository deviceTokens,
      NotificationPolicy policy,
      NotificationPublisher publisher,
      PushDispatcher pushDispatcher,
      AdminNotificationProperties adminProperties,
      ObjectMapper objectMapper,
      EntityManager entityManager,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    this.campaigns = campaigns;
    this.audienceService = audienceService;
    this.settingsRepository = settingsRepository;
    this.deviceTokens = deviceTokens;
    this.policy = policy;
    this.publisher = publisher;
    this.pushDispatcher = pushDispatcher;
    this.adminProperties = adminProperties;
    this.objectMapper = objectMapper;
    this.entityManager = entityManager;
    this.clock = clock;
    this.txTemplate = new TransactionTemplate(transactionManager);
  }

  @Async("notificationCampaignTaskExecutor")
  public void processClaimedAsync(UUID campaignId) {
    processClaimedCampaign(campaignId);
  }

  public boolean claimAndDispatch(
      UUID campaignId, Collection<NotificationCampaignStatus> allowedStatuses) {
    Boolean claimed =
        txTemplate.execute(
            status ->
                campaigns.claimForProcessing(campaignId, allowedStatuses, Instant.now(clock))
                    == 1);
    if (!Boolean.TRUE.equals(claimed)) {
      return false;
    }
    processClaimedCampaign(campaignId);
    return true;
  }

  public void processClaimedCampaign(UUID campaignId) {
    NotificationCampaign initial =
        txTemplate.execute(status -> campaigns.findById(campaignId).orElse(null));
    if (initial == null || initial.getStatus() != NotificationCampaignStatus.PROCESSING) {
      return;
    }

    NormalizedAudience audience =
        AdminNotificationSupport.fromAudienceMap(initial.getAudienceFilter());
    int batchSize = adminProperties.batchSize();
    String dedupeKey = "campaign:" + campaignId;
    String dataJson = serializeCampaignData(initial);

    try {
      AtomicReference<UUID> afterUserId = new AtomicReference<>(null);
      while (true) {
        BatchDispatchOutcome outcome =
            txTemplate.execute(
                status ->
                    deliverNextBatch(
                        campaignId, initial, audience, dedupeKey, dataJson, afterUserId.get(), batchSize));
        if (outcome == null || outcome.empty()) {
          break;
        }
        afterUserId.set(outcome.lastUserId());

        for (DispatchedItem item : outcome.items()) {
          publisher.publishToUser(item.userId(), item.notificationId());
          if (!item.pushTokens().isEmpty()) {
            pushDispatcher.dispatchToTokens(item.userId(), item.pushMessage(), item.pushTokens());
          }
        }
      }

      txTemplate.executeWithoutResult(
          status -> {
            NotificationCampaign latest = campaigns.findById(campaignId).orElse(null);
            if (latest == null || latest.getStatus() != NotificationCampaignStatus.PROCESSING) {
              return;
            }
            latest.setStatus(
                latest.getFailedCount() > 0
                    ? NotificationCampaignStatus.PARTIAL_FAILED
                    : NotificationCampaignStatus.COMPLETED);
            latest.setCompletedAt(Instant.now(clock));
            campaigns.saveAndFlush(latest);
          });
    } catch (RuntimeException ex) {
      log.error("Notification campaign {} dispatch aborted", campaignId, ex);
      txTemplate.executeWithoutResult(
          status -> {
            NotificationCampaign latest = campaigns.findById(campaignId).orElse(null);
            if (latest == null || latest.getStatus() != NotificationCampaignStatus.PROCESSING) {
              return;
            }
            latest.setStatus(NotificationCampaignStatus.FAILED);
            latest.setCompletedAt(Instant.now(clock));
            String msg = ex.getMessage();
            latest.setFailureSummary(
                msg == null ? ex.getClass().getSimpleName() : msg.substring(0, Math.min(500, msg.length())));
            campaigns.saveAndFlush(latest);
          });
    }
  }

  private BatchDispatchOutcome deliverNextBatch(
      UUID campaignId,
      NotificationCampaign snapshot,
      NormalizedAudience audience,
      String dedupeKey,
      String dataJson,
      UUID afterUserId,
      int batchSize) {
    List<User> users = audienceService.findNextBatch(audience, afterUserId, batchSize);
    if (users.isEmpty()) {
      return new BatchDispatchOutcome(true, afterUserId, List.of());
    }

    List<UUID> userIds = users.stream().map(User::getId).toList();
    Map<UUID, NotificationSettings> settingsMap =
        settingsRepository.findAllById(userIds).stream()
            .collect(Collectors.toMap(NotificationSettings::getUserId, Function.identity()));
    Map<UUID, List<DeviceToken>> tokenMap =
        deviceTokens.findByUserIdInOrderByLastSeenAtAsc(userIds).stream()
            .collect(Collectors.groupingBy(DeviceToken::getUserId));

    int targeted = 0;
    int delivered = 0;
    int pushed = 0;
    int suppressed = 0;
    int duplicates = 0;
    int failed = 0;
    List<DispatchedItem> items = new ArrayList<>();
    Instant now = Instant.now(clock);

    for (User user : users) {
      targeted++;
      try {
        NotificationSettings settings = settingsMap.get(user.getId());
        if (settings == null) {
          settings = defaultSettings(user.getId());
        }
        ZoneId zone = zoneOrDefault(user.getTimezone());
        NotifyOutcome policyOutcome =
            policy.evaluate(settings, NotificationType.SYSTEM, LocalTime.now(clock.withZone(zone)));
        if (policyOutcome == NotifyOutcome.SUPPRESSED_DISABLED
            || policyOutcome == NotifyOutcome.SUPPRESSED_DND_REMINDER) {
          suppressed++;
          continue;
        }

        boolean useEn =
            settings.getLanguage() != null
                && settings.getLanguage().toLowerCase(Locale.ROOT).startsWith("en");
        String titleTemplate =
            useEn && notBlank(snapshot.getTitleEn()) ? snapshot.getTitleEn() : snapshot.getTitleVi();
        String bodyTemplate =
            useEn && notBlank(snapshot.getBodyEn()) ? snapshot.getBodyEn() : snapshot.getBodyVi();
        String pushTitleTemplate =
            useEn && notBlank(snapshot.getPushTitleEn())
                ? snapshot.getPushTitleEn()
                : (notBlank(snapshot.getPushTitleVi()) ? snapshot.getPushTitleVi() : titleTemplate);
        String pushBodyTemplate =
            useEn && notBlank(snapshot.getPushBodyEn())
                ? snapshot.getPushBodyEn()
                : (notBlank(snapshot.getPushBodyVi()) ? snapshot.getPushBodyVi() : bodyTemplate);

        String title =
            AdminNotificationSupport.renderText(
                titleTemplate, snapshot.getVariables(), user.getDisplayName(), 200);
        String body =
            AdminNotificationSupport.renderText(
                bodyTemplate, snapshot.getVariables(), user.getDisplayName(), 1000);
        String pushTitle =
            AdminNotificationSupport.renderText(
                pushTitleTemplate, snapshot.getVariables(), user.getDisplayName(), 200);
        String pushBody =
            AdminNotificationSupport.renderText(
                pushBodyTemplate, snapshot.getVariables(), user.getDisplayName(), 1000);

        @SuppressWarnings("unchecked")
        List<UUID> insertedIds =
            entityManager
                .createNativeQuery(
                    """
                    INSERT INTO notifications (user_id, type, title, body, data, dedupe_key, created_at)
                    VALUES (:userId, :type, :title, :body, CAST(:data AS jsonb), :dedupeKey, :createdAt)
                    ON CONFLICT (user_id, dedupe_key) WHERE dedupe_key IS NOT NULL DO NOTHING
                    RETURNING id
                    """)
                .setParameter("userId", user.getId())
                .setParameter("type", NotificationType.SYSTEM.name())
                .setParameter("title", title)
                .setParameter("body", body)
                .setParameter("data", dataJson)
                .setParameter("dedupeKey", dedupeKey)
                .setParameter("createdAt", now)
                .getResultList();

        if (insertedIds.isEmpty()) {
          duplicates++;
          continue;
        }

        UUID notificationId = insertedIds.get(0);
        delivered++;

        List<String> matchingTokens = List.of();
        if (policyOutcome == NotifyOutcome.SENT) {
          matchingTokens =
              filterMatchingTokens(tokenMap.getOrDefault(user.getId(), List.of()), audience);
          if (!matchingTokens.isEmpty()) {
            pushed++;
          }
        } else if (policyOutcome == NotifyOutcome.SUPPRESSED_PUSH_ONLY) {
          suppressed++;
        }

        items.add(
            new DispatchedItem(
                user.getId(),
                notificationId,
                new PushMessage(
                    NotificationType.SYSTEM.name(),
                    notificationId.toString(),
                    pushTitle,
                    pushBody),
                matchingTokens));
      } catch (RuntimeException ex) {
        failed++;
        log.warn("Failed delivering campaign {} to user {}", campaignId, user.getId(), ex);
      }
    }

    NotificationCampaign managed = campaigns.findById(campaignId).orElseThrow();
    managed.setTargetedUsers(managed.getTargetedUsers() + targeted);
    managed.setDeliveredInApp(managed.getDeliveredInApp() + delivered);
    managed.setPushDispatched(managed.getPushDispatched() + pushed);
    managed.setSuppressedCount(managed.getSuppressedCount() + suppressed);
    managed.setDuplicateCount(managed.getDuplicateCount() + duplicates);
    managed.setFailedCount(managed.getFailedCount() + failed);
    campaigns.saveAndFlush(managed);

    return new BatchDispatchOutcome(false, users.get(users.size() - 1).getId(), items);
  }

  private static List<String> filterMatchingTokens(
      List<DeviceToken> tokens, NormalizedAudience audience) {
    if (tokens == null || tokens.isEmpty()) {
      return List.of();
    }
    return tokens.stream()
        .filter(
            t ->
                (audience.platforms().isEmpty() || audience.platforms().contains(t.getPlatform()))
                    && (audience.appVersions().isEmpty()
                        || (t.getAppVersion() != null
                            && audience.appVersions().contains(t.getAppVersion()))))
        .map(DeviceToken::getToken)
        .toList();
  }

  private String serializeCampaignData(NotificationCampaign campaign) {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("campaignId", campaign.getId().toString());
    if (notBlank(campaign.getDeepLink())) {
      data.put("deepLink", campaign.getDeepLink());
    }
    try {
      return objectMapper.writeValueAsString(data);
    } catch (Exception e) {
      return "{}";
    }
  }

  private static NotificationSettings defaultSettings(UUID userId) {
    NotificationSettings s = new NotificationSettings();
    s.setUserId(userId);
    s.setLanguage("vi");
    s.setPushEnabled(true);
    s.setDndEnabled(false);
    return s;
  }

  private static ZoneId zoneOrDefault(String timezone) {
    try {
      return timezone == null || timezone.isBlank()
          ? AdminNotificationSupport.ADMIN_ZONE
          : ZoneId.of(timezone);
    } catch (DateTimeException e) {
      return AdminNotificationSupport.ADMIN_ZONE;
    }
  }

  private static boolean notBlank(String value) {
    return value != null && !value.isBlank();
  }

  private record DispatchedItem(
      UUID userId, UUID notificationId, PushMessage pushMessage, List<String> pushTokens) {}

  private record BatchDispatchOutcome(
      boolean empty, UUID lastUserId, List<DispatchedItem> items) {}
}
