package com.healthcare.kallo.service.game.impl;

import com.healthcare.kallo.config.GameProperties;
import com.healthcare.kallo.event.game.BadgeEarnedEvent;
import com.healthcare.kallo.event.game.FriendOvertakeEvent;
import com.healthcare.kallo.model.game.Badge;
import com.healthcare.kallo.model.sys.enums.NotificationType;
import com.healthcare.kallo.repository.game.BadgeRepository;
import com.healthcare.kallo.service.game.GameNotifier;
import com.healthcare.kallo.service.sys.NotificationService;
import com.healthcare.kallo.service.sys.NotifyCommand;
import com.healthcare.kallo.service.sys.NotifyOutcome;
import com.healthcare.kallo.service.sys.RealtimePublisher;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class GameNotifierImpl implements GameNotifier {
  private static final Logger log = LoggerFactory.getLogger(GameNotifierImpl.class);
  private final RealtimePublisher realtime;
  private final NotificationService notifications;
  private final BadgeRepository badges;
  private final Clock clock;
  private final GameProperties properties;

  public GameNotifierImpl(
      RealtimePublisher realtime,
      NotificationService notifications,
      BadgeRepository badges,
      Clock clock,
      GameProperties properties) {
    this.realtime = realtime;
    this.notifications = notifications;
    this.badges = badges;
    this.clock = clock;
    this.properties = properties;
  }

  @Override
  public void badgeEarned(BadgeEarnedEvent event) {
    Badge badge = badges.findById(event.badgeId()).orElse(null);
    Map<String, Object> badgePayload = new HashMap<>();
    badgePayload.put("id", event.badgeId());
    if (badge != null) {
      badgePayload.put("name", badge.getName());
      if (badge.getRuleType() != null) {
        badgePayload.put("ruleType", badge.getRuleType().name());
      }
      if (badge.getThreshold() != null) {
        badgePayload.put("threshold", badge.getThreshold());
      }
    }
    Map<String, Object> payload = Map.of("badge", badgePayload, "points", event.points());
    publish(event.userId(), "BADGE_EARNED", payload, NotificationType.BADGE_EARNED,
        Map.of("badgeId", event.badgeId()), "badge:" + event.badgeId(), false);
  }

  @Override
  public void friendOvertaken(FriendOvertakeEvent event) {
    LocalDate today = LocalDate.now(clock.withZone(properties.leaderboard().zone()));
    String dedupeKey = "overtake:" + event.overtakerId() + ":" + today;
    Map<String, Object> overtakerPayload = new HashMap<>();
    overtakerPayload.put("id", event.overtakerId());
    if (event.overtakerDisplayName() != null) {
      overtakerPayload.put("displayName", event.overtakerDisplayName());
    }
    Map<String, Object> payload = Map.of(
        "metric", event.metric().name(),
        "overtaker", overtakerPayload,
        "overtakerValue", event.overtakerValue(),
        "yourValue", event.victimValue());
    Map<String, Object> data = Map.of(
        "metric", event.metric().name(),
        "overtakerId", event.overtakerId(),
        "overtakerValue", event.overtakerValue(),
        "yourValue", event.victimValue());
    publish(event.victimId(), "FRIEND_OVERTAKE", payload, NotificationType.FRIEND_OVERTAKE,
        data, dedupeKey, true);
  }

  private void publish(UUID userId, String realtimeType, Map<String, Object> payload,
      NotificationType notificationType, Map<String, Object> data, String dedupeKey,
      boolean suppressRealtimeWhenDisabled) {
    NotifyOutcome outcome = null;
    try {
      outcome = notifications.notify(new NotifyCommand(userId, notificationType, payload,
          data.entrySet().stream().collect(java.util.stream.Collectors.toMap(
              Map.Entry::getKey, entry -> String.valueOf(entry.getValue()))), dedupeKey));
    } catch (RuntimeException exception) {
      log.warn("GAME notification persistence failed for {}", userId, exception);
    }
    if (outcome == NotifyOutcome.DUPLICATE) return;
    if (suppressRealtimeWhenDisabled && outcome == NotifyOutcome.SUPPRESSED_DISABLED) return;
    try {
      realtime.sendToUser(userId, "/queue/game-events", realtimeType, payload);
    } catch (RuntimeException exception) {
      log.warn("GAME realtime notification failed for {}", userId, exception);
    }
  }
}
