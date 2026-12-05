package com.healthcare.kallo.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import com.healthcare.kallo.event.game.BadgeEarnedEvent;
import com.healthcare.kallo.event.game.FriendRemovedEvent;
import com.healthcare.kallo.event.game.FriendRequestAcceptedEvent;
import com.healthcare.kallo.event.game.FriendRequestCancelledEvent;
import com.healthcare.kallo.event.game.FriendRequestDeclinedEvent;
import com.healthcare.kallo.event.game.FriendRequestReceivedEvent;
import com.healthcare.kallo.event.game.LeaderboardSharingChangedEvent;
import com.healthcare.kallo.event.game.PointsIncreasedEvent;
import com.healthcare.kallo.model.game.enums.LeaderboardMetric;
import com.healthcare.kallo.service.sys.RealtimePublisher;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class GameNotificationEventListenerTest {
  @Test
  void publishesFriendEventsToGameQueue() {
    GameNotifier notifier = Mockito.mock(GameNotifier.class);
    RealtimePublisher realtime = Mockito.mock(RealtimePublisher.class);
    LeaderboardChangeNotifier leaderboard = Mockito.mock(LeaderboardChangeNotifier.class);
    FriendOvertakeDetector overtakeDetector = Mockito.mock(FriendOvertakeDetector.class);
    GameNotificationEventListener listener = new GameNotificationEventListener(
        notifier, realtime, leaderboard, overtakeDetector);
    UUID recipient = UUID.randomUUID();
    UUID request = UUID.randomUUID();
    UUID friend = UUID.randomUUID();

    listener.onFriendRequest(new FriendRequestReceivedEvent(recipient, request, friend));
    listener.onFriendAccepted(new FriendRequestAcceptedEvent(recipient, friend));
    listener.onFriendDeclined(new FriendRequestDeclinedEvent(recipient, request, friend));
    listener.onFriendCancelled(new FriendRequestCancelledEvent(recipient, request, friend));
    listener.onFriendRemoved(new FriendRemovedEvent(recipient, friend));

    verify(realtime).sendToUser(recipient, "/queue/game-events", "FRIEND_REQUEST_RECEIVED",
        java.util.Map.of("requestId", request, "user", java.util.Map.of("id", friend)));
    verify(realtime).sendToUser(recipient, "/queue/game-events", "FRIEND_REQUEST_ACCEPTED",
        java.util.Map.of("user", java.util.Map.of("id", friend)));
    verify(realtime).sendToUser(recipient, "/queue/game-events", "FRIEND_REQUEST_DECLINED",
        java.util.Map.of("requestId", request, "user", java.util.Map.of("id", friend)));
    verify(realtime).sendToUser(recipient, "/queue/game-events", "FRIEND_REQUEST_CANCELLED",
        java.util.Map.of("requestId", request, "user", java.util.Map.of("id", friend)));
    verify(realtime).sendToUser(recipient, "/queue/game-events", "FRIEND_REMOVED",
        java.util.Map.of("user", java.util.Map.of("id", friend)));
  }

  @Test
  void delegatesSharingChangeAndPointsIncrease() {
    GameNotifier notifier = Mockito.mock(GameNotifier.class);
    RealtimePublisher realtime = Mockito.mock(RealtimePublisher.class);
    LeaderboardChangeNotifier leaderboard = Mockito.mock(LeaderboardChangeNotifier.class);
    FriendOvertakeDetector overtakeDetector = Mockito.mock(FriendOvertakeDetector.class);
    GameNotificationEventListener listener = new GameNotificationEventListener(
        notifier, realtime, leaderboard, overtakeDetector);
    UUID userId = UUID.randomUUID();

    listener.onLeaderboardSharingChanged(
        new LeaderboardSharingChangedEvent(userId, LeaderboardMetric.POINTS, false));
    listener.onPointsIncreased(new PointsIncreasedEvent(userId, 10L, 30L));

    verify(leaderboard).sharingChanged(userId, LeaderboardMetric.POINTS, false);
    verify(overtakeDetector).detectAndNotify(userId, 10L, 30L);
  }

  @Test
  void notificationFailureDoesNotEscapeListener() {
    GameNotifier notifier = Mockito.mock(GameNotifier.class);
    RealtimePublisher realtime = Mockito.mock(RealtimePublisher.class);
    LeaderboardChangeNotifier leaderboard = Mockito.mock(LeaderboardChangeNotifier.class);
    FriendOvertakeDetector overtakeDetector = Mockito.mock(FriendOvertakeDetector.class);
    doThrow(new IllegalStateException()).when(notifier).badgeEarned(Mockito.any());

    new GameNotificationEventListener(notifier, realtime, leaderboard, overtakeDetector)
        .onBadge(new BadgeEarnedEvent(UUID.randomUUID(), UUID.randomUUID(), 10));
  }

  @Test
  void listenersRunAfterCommitOnGameExecutor() throws Exception {
    assertAfterCommitAsync(GameNotificationEventListener.class.getMethod("onBadge", BadgeEarnedEvent.class));
    assertAfterCommitAsync(GameNotificationEventListener.class.getMethod("onFriendDeclined", FriendRequestDeclinedEvent.class));
    assertAfterCommitAsync(GameNotificationEventListener.class.getMethod("onFriendCancelled", FriendRequestCancelledEvent.class));
    assertAfterCommitAsync(GameNotificationEventListener.class.getMethod("onFriendRemoved", FriendRemovedEvent.class));
    assertAfterCommitAsync(GameNotificationEventListener.class.getMethod("onLeaderboardSharingChanged", LeaderboardSharingChangedEvent.class));
    assertAfterCommitAsync(GameNotificationEventListener.class.getMethod("onPointsIncreased", PointsIncreasedEvent.class));
  }

  private void assertAfterCommitAsync(java.lang.reflect.Method method) {
    assertThat(method.getAnnotation(org.springframework.scheduling.annotation.Async.class).value())
        .isEqualTo("gameTaskExecutor");
    assertThat(method.getAnnotation(org.springframework.transaction.event.TransactionalEventListener.class).phase())
        .isEqualTo(org.springframework.transaction.event.TransactionPhase.AFTER_COMMIT);
  }
}
