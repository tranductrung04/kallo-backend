package com.healthcare.kallo.service.game;

import com.healthcare.kallo.config.GameProperties;
import com.healthcare.kallo.model.game.UserGameSettings;
import com.healthcare.kallo.model.game.enums.LeaderboardMetric;
import com.healthcare.kallo.repository.game.FriendshipRepository;
import com.healthcare.kallo.repository.game.UserGameSettingsRepository;
import com.healthcare.kallo.service.sys.RealtimePublisher;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.stereotype.Component;

@Component
public class LeaderboardChangeNotifier implements SmartLifecycle {
  private static final Logger log = LoggerFactory.getLogger(LeaderboardChangeNotifier.class);

  private final LeaderboardService leaderboard;
  private final FriendshipRepository friendships;
  private final UserGameSettingsRepository settings;
  private final RealtimePublisher realtime;
  private final SimpUserRegistry onlineUsers;
  private final GameProperties properties;
  private final Clock clock;
  private final Duration debounce;
  private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(
      runnable -> {
        Thread thread = new Thread(runnable, "kallo-game-leaderboard");
        thread.setDaemon(true);
        return thread;
      });
  private final Map<Key, ScheduledFuture<?>> pending = new ConcurrentHashMap<>();
  private volatile boolean running;

  public LeaderboardChangeNotifier(
      LeaderboardService leaderboard,
      FriendshipRepository friendships,
      UserGameSettingsRepository settings,
      RealtimePublisher realtime,
      SimpUserRegistry onlineUsers,
      GameProperties properties,
      Clock clock) {
    this.leaderboard = leaderboard;
    this.friendships = friendships;
    this.settings = settings;
    this.realtime = realtime;
    this.onlineUsers = onlineUsers;
    this.properties = properties;
    this.clock = clock;
    this.debounce = properties.leaderboard().pushDebounce();
  }

  public void changed(UUID userId, LeaderboardMetric metric) {
    if (!running || userId == null || metric == null) return;
    if (metric == LeaderboardMetric.STEPS && !properties.leaderboard().stepsEnabled()) return;
    Key key = new Key(userId, metric);
    try {
      ScheduledFuture<?> previous = pending.put(key, executor.schedule(
          () -> publish(key), debounce.toMillis(), TimeUnit.MILLISECONDS));
      if (previous != null) previous.cancel(false);
    } catch (java.util.concurrent.RejectedExecutionException ignored) {
      log.debug("Leaderboard update skipped while notifier is stopping");
    }
  }

  public void stepsChanged(UUID userId, LocalDate date) {
    if (!running || userId == null || !properties.leaderboard().stepsEnabled()) return;
    if (date != null && !isInCurrentWeek(date)) return;
    changed(userId, LeaderboardMetric.STEPS);
  }

  public void sharingChanged(UUID userId, LeaderboardMetric metric, boolean visible) {
    if (!running || userId == null || metric == null) return;
    if (metric == LeaderboardMetric.STEPS && !properties.leaderboard().stepsEnabled()) return;
    if (!visible) {
      ScheduledFuture<?> queued = pending.remove(new Key(userId, metric));
      if (queued != null) queued.cancel(false);
    }
    try {
      Long value = visible ? leaderboard.valueOf(userId, metric) : null;
      List<UUID> recipients = friendships.findAcceptedFriendIds(userId);
      for (UUID recipient : recipients) {
        if (onlineUsers.getUser(recipient.toString()) == null) continue;
        realtime.sendToUser(recipient, "/queue/leaderboard", "LEADERBOARD_VISIBILITY_CHANGED",
            new LeaderboardVisibilityChange(metric, userId, visible, value));
      }
    } catch (RuntimeException exception) {
      log.warn("Failed to publish leaderboard visibility change for user {}", userId, exception);
    }
  }

  private boolean isInCurrentWeek(LocalDate date) {
    ZoneId zone = properties.leaderboard().zone();
    LocalDate today = clock.instant().atZone(zone).toLocalDate();
    LocalDate weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    LocalDate weekEnd = weekStart.plusDays(6);
    return !date.isBefore(weekStart) && !date.isAfter(weekEnd);
  }

  private void publish(Key key) {
    pending.remove(key);
    try {
      if (key.metric() == LeaderboardMetric.STEPS && !properties.leaderboard().stepsEnabled()) return;
      UserGameSettings ownerSettings = settings.findById(key.userId()).orElse(null);
      if (!shares(ownerSettings, key.metric())) return;
      long value = leaderboard.valueOf(key.userId(), key.metric());
      Set<UUID> recipients = new java.util.HashSet<>(friendships.findAcceptedFriendIds(key.userId()));
      recipients.add(key.userId());
      for (UUID recipient : recipients) {
        if (onlineUsers.getUser(recipient.toString()) == null) continue;
        realtime.sendToUser(recipient, "/queue/leaderboard", "LEADERBOARD_UPDATE",
            new LeaderboardUpdate(key.metric(), key.userId(), value));
      }
    } catch (RuntimeException exception) {
      log.warn("Failed to publish leaderboard update for user {}", key.userId(), exception);
    }
  }

  private boolean shares(UserGameSettings settings, LeaderboardMetric metric) {
    if (settings == null) return true;
    return switch (metric) {
      case STREAK -> settings.isShareStreak();
      case POINTS -> settings.isSharePoints();
      case STEPS -> settings.isShareSteps();
    };
  }

  @Override
  public void start() {
    running = true;
  }

  @Override
  public void stop() {
    running = false;
    pending.values().forEach(future -> future.cancel(false));
    pending.clear();
    executor.shutdownNow();
  }

  @Override
  public boolean isRunning() {
    return running;
  }

  public record LeaderboardUpdate(LeaderboardMetric metric, UUID userId, long value) {}

  public record LeaderboardVisibilityChange(
      LeaderboardMetric metric, UUID userId, boolean visible, Long value) {}

  private record Key(UUID userId, LeaderboardMetric metric) {}
}
