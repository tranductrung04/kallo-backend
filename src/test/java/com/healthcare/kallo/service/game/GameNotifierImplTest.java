package com.healthcare.kallo.service.game;

import static com.healthcare.kallo.config.GamePropertiesFixture.defaults;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.healthcare.kallo.event.game.BadgeEarnedEvent;
import com.healthcare.kallo.event.game.FriendOvertakeEvent;
import com.healthcare.kallo.model.game.Badge;
import com.healthcare.kallo.model.game.enums.LeaderboardMetric;
import com.healthcare.kallo.model.sys.enums.NotificationType;
import com.healthcare.kallo.repository.game.BadgeRepository;
import com.healthcare.kallo.service.game.impl.GameNotifierImpl;
import com.healthcare.kallo.service.sys.NotificationService;
import com.healthcare.kallo.service.sys.NotifyCommand;
import com.healthcare.kallo.service.sys.NotifyOutcome;
import com.healthcare.kallo.service.sys.RealtimePublisher;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

class GameNotifierImplTest {
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-11-16T18:00:00Z"), ZoneOffset.UTC);

  @Test
  void publishesBadgeToRealtimeAndNotificationCenter() {
    RealtimePublisher realtime = Mockito.mock(RealtimePublisher.class);
    NotificationService notifications = Mockito.mock(NotificationService.class);
    BadgeRepository badges = Mockito.mock(BadgeRepository.class);
    UUID userId = UUID.randomUUID();
    UUID badgeId = UUID.randomUUID();
    Badge badge = new Badge();
    badge.setId(badgeId);
    badge.setName("Seven");
    when(badges.findById(badgeId)).thenReturn(Optional.of(badge));

    new GameNotifierImpl(realtime, notifications, badges, FIXED_CLOCK, defaults())
        .badgeEarned(new BadgeEarnedEvent(userId, badgeId, 20));

    verify(realtime).sendToUser(any(), eq("/queue/game-events"), eq("BADGE_EARNED"), any());
    verify(notifications).notify(any());
  }

  @Test
  void friendOvertakenPersistsDailyDeduplicatedNotificationAndPushesRealtime() {
    RealtimePublisher realtime = Mockito.mock(RealtimePublisher.class);
    NotificationService notifications = Mockito.mock(NotificationService.class);
    BadgeRepository badges = Mockito.mock(BadgeRepository.class);
    UUID victimId = UUID.randomUUID();
    UUID overtakerId = UUID.randomUUID();
    when(notifications.notify(any())).thenReturn(NotifyOutcome.SENT);

    new GameNotifierImpl(realtime, notifications, badges, FIXED_CLOCK, defaults())
        .friendOvertaken(new FriendOvertakeEvent(
            victimId, overtakerId, "An Khong", LeaderboardMetric.POINTS, 30L, 20L));

    ArgumentCaptor<NotifyCommand> commandCaptor = ArgumentCaptor.forClass(NotifyCommand.class);
    verify(notifications).notify(commandCaptor.capture());
    NotifyCommand command = commandCaptor.getValue();
    assertThat(command.userId()).isEqualTo(victimId);
    assertThat(command.type()).isEqualTo(NotificationType.FRIEND_OVERTAKE);
    assertThat(command.dedupeKey()).isEqualTo("overtake:" + overtakerId + ":2026-11-17");

    @SuppressWarnings("unchecked")
    ArgumentCaptor<Map<String, Object>> payloadCaptor = ArgumentCaptor.forClass(Map.class);
    verify(realtime).sendToUser(eq(victimId), eq("/queue/game-events"),
        eq("FRIEND_OVERTAKE"), payloadCaptor.capture());
    Map<String, Object> payload = payloadCaptor.getValue();
    assertThat(payload).containsEntry("metric", "POINTS")
        .containsEntry("overtakerValue", 30L)
        .containsEntry("yourValue", 20L);
    @SuppressWarnings("unchecked")
    Map<String, Object> overtaker = (Map<String, Object>) payload.get("overtaker");
    assertThat(overtaker).containsEntry("id", overtakerId)
        .containsEntry("displayName", "An Khong")
        .doesNotContainKeys("email", "weightKg");
  }

  @Test
  void friendOvertakenSkipsRealtimeWhenDuplicateOrSuppressedDisabled() {
    RealtimePublisher realtime = Mockito.mock(RealtimePublisher.class);
    NotificationService notifications = Mockito.mock(NotificationService.class);
    BadgeRepository badges = Mockito.mock(BadgeRepository.class);
    GameNotifierImpl notifier =
        new GameNotifierImpl(realtime, notifications, badges, FIXED_CLOCK, defaults());
    FriendOvertakeEvent event = new FriendOvertakeEvent(
        UUID.randomUUID(), UUID.randomUUID(), "An Khong", LeaderboardMetric.POINTS, 30L, 20L);

    when(notifications.notify(any())).thenReturn(NotifyOutcome.DUPLICATE);
    notifier.friendOvertaken(event);

    when(notifications.notify(any())).thenReturn(NotifyOutcome.SUPPRESSED_DISABLED);
    notifier.friendOvertaken(event);

    verify(realtime, never()).sendToUser(any(), any(), any(), any());
  }

  @Test
  void friendOvertakenStillPushesRealtimeWhenNotificationPersistenceFails() {
    RealtimePublisher realtime = Mockito.mock(RealtimePublisher.class);
    NotificationService notifications = Mockito.mock(NotificationService.class);
    BadgeRepository badges = Mockito.mock(BadgeRepository.class);
    when(notifications.notify(any())).thenThrow(new IllegalStateException("db down"));
    UUID victimId = UUID.randomUUID();

    new GameNotifierImpl(realtime, notifications, badges, FIXED_CLOCK, defaults())
        .friendOvertaken(new FriendOvertakeEvent(
            victimId, UUID.randomUUID(), "An Khong", LeaderboardMetric.POINTS, 30L, 20L));

    verify(realtime).sendToUser(eq(victimId), eq("/queue/game-events"), eq("FRIEND_OVERTAKE"), any());
  }
}
