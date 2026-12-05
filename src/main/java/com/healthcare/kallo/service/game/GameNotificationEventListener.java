package com.healthcare.kallo.service.game;

import com.healthcare.kallo.event.game.BadgeEarnedEvent;
import com.healthcare.kallo.event.game.FriendRemovedEvent;
import com.healthcare.kallo.event.game.FriendRequestAcceptedEvent;
import com.healthcare.kallo.event.game.FriendRequestCancelledEvent;
import com.healthcare.kallo.event.game.FriendRequestDeclinedEvent;
import com.healthcare.kallo.event.game.FriendRequestReceivedEvent;
import com.healthcare.kallo.event.game.LeaderboardSharingChangedEvent;
import com.healthcare.kallo.event.game.PointsIncreasedEvent;
import com.healthcare.kallo.service.sys.RealtimePublisher;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class GameNotificationEventListener {
  private static final Logger log = LoggerFactory.getLogger(GameNotificationEventListener.class);
  private final GameNotifier notifier;
  private final RealtimePublisher realtime;
  private final LeaderboardChangeNotifier leaderboard;
  private final FriendOvertakeDetector overtakeDetector;

  public GameNotificationEventListener(
      GameNotifier notifier,
      RealtimePublisher realtime,
      LeaderboardChangeNotifier leaderboard,
      FriendOvertakeDetector overtakeDetector) {
    this.notifier = notifier;
    this.realtime = realtime;
    this.leaderboard = leaderboard;
    this.overtakeDetector = overtakeDetector;
  }

  @Async("gameTaskExecutor")
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onBadge(BadgeEarnedEvent event) {
    safely(() -> notifier.badgeEarned(event));
  }

  @Async("gameTaskExecutor")
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onFriendRequest(FriendRequestReceivedEvent event) {
    safely(() -> realtime.sendToUser(event.recipientId(), "/queue/game-events", "FRIEND_REQUEST_RECEIVED",
        Map.of("requestId", event.requestId(), "user", Map.of("id", event.requesterId()))));
  }

  @Async("gameTaskExecutor")
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onFriendAccepted(FriendRequestAcceptedEvent event) {
    safely(() -> realtime.sendToUser(event.recipientId(), "/queue/game-events", "FRIEND_REQUEST_ACCEPTED",
        Map.of("user", Map.of("id", event.friendId()))));
  }

  @Async("gameTaskExecutor")
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onFriendDeclined(FriendRequestDeclinedEvent event) {
    safely(() -> realtime.sendToUser(event.recipientId(), "/queue/game-events", "FRIEND_REQUEST_DECLINED",
        Map.of("requestId", event.requestId(), "user", Map.of("id", event.declinedByUserId()))));
  }

  @Async("gameTaskExecutor")
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onFriendCancelled(FriendRequestCancelledEvent event) {
    safely(() -> realtime.sendToUser(event.recipientId(), "/queue/game-events", "FRIEND_REQUEST_CANCELLED",
        Map.of("requestId", event.requestId(), "user", Map.of("id", event.cancelledByUserId()))));
  }

  @Async("gameTaskExecutor")
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onFriendRemoved(FriendRemovedEvent event) {
    safely(() -> realtime.sendToUser(event.recipientId(), "/queue/game-events", "FRIEND_REMOVED",
        Map.of("user", Map.of("id", event.removedByUserId()))));
  }

  @Async("gameTaskExecutor")
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onLeaderboardSharingChanged(LeaderboardSharingChangedEvent event) {
    safely(() -> leaderboard.sharingChanged(event.userId(), event.metric(), event.visible()));
  }

  @Async("gameTaskExecutor")
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onPointsIncreased(PointsIncreasedEvent event) {
    safely(() -> overtakeDetector.detectAndNotify(
        event.userId(), event.previousPoints(), event.newPoints()));
  }

  private void safely(Runnable action) {
    try { action.run(); } catch (RuntimeException exception) {
      log.warn("GAME notification failed", exception);
    }
  }
}
