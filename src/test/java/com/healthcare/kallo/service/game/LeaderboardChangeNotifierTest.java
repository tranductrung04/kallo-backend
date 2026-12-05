package com.healthcare.kallo.service.game;

import static com.healthcare.kallo.config.GamePropertiesFixture.defaults;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.healthcare.kallo.config.GameProperties;
import com.healthcare.kallo.model.game.UserGameSettings;
import com.healthcare.kallo.model.game.enums.LeaderboardMetric;
import com.healthcare.kallo.repository.game.FriendshipRepository;
import com.healthcare.kallo.repository.game.UserGameSettingsRepository;
import com.healthcare.kallo.service.game.LeaderboardChangeNotifier.LeaderboardUpdate;
import com.healthcare.kallo.service.game.LeaderboardChangeNotifier.LeaderboardVisibilityChange;
import com.healthcare.kallo.service.sys.RealtimePublisher;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.user.SimpUser;
import org.springframework.messaging.simp.user.SimpUserRegistry;

class LeaderboardChangeNotifierTest {
  // 2026-11-18 is Wednesday in Asia/Ho_Chi_Minh (week is 2026-11-16 Mon .. 2026-11-22 Sun).
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-11-18T10:00:00Z"), ZoneOffset.UTC);

  private final LeaderboardService leaderboard = mock(LeaderboardService.class);
  private final FriendshipRepository friendships = mock(FriendshipRepository.class);
  private final UserGameSettingsRepository settings = mock(UserGameSettingsRepository.class);
  private final RealtimePublisher realtime = mock(RealtimePublisher.class);
  private final SimpUserRegistry onlineUsers = mock(SimpUserRegistry.class);
  private LeaderboardChangeNotifier notifier;

  @BeforeEach
  void setUp() {
    notifier = createNotifier(true, Duration.ofMillis(10));
    notifier.start();
  }

  @AfterEach
  void tearDown() {
    if (notifier != null) {
      notifier.stop();
    }
  }

  @Test
  void stepsChangedPushesLeaderboardUpdateForCurrentWeekWhenEnabledAndShared() {
    UUID userId = UUID.randomUUID();
    UUID onlineFriend = UUID.randomUUID();
    UUID offlineFriend = UUID.randomUUID();
    UserGameSettings userSettings = settings(userId, true, true, true);

    when(settings.findById(userId)).thenReturn(Optional.of(userSettings));
    when(leaderboard.valueOf(userId, LeaderboardMetric.STEPS)).thenReturn(8_500L);
    when(friendships.findAcceptedFriendIds(userId)).thenReturn(List.of(onlineFriend, offlineFriend));
    when(onlineUsers.getUser(userId.toString())).thenReturn(mock(SimpUser.class));
    when(onlineUsers.getUser(onlineFriend.toString())).thenReturn(mock(SimpUser.class));
    when(onlineUsers.getUser(offlineFriend.toString())).thenReturn(null);

    notifier.stepsChanged(userId, LocalDate.of(2026, 11, 18));

    LeaderboardUpdate expected = new LeaderboardUpdate(LeaderboardMetric.STEPS, userId, 8_500L);
    verify(realtime, timeout(1_000)).sendToUser(userId, "/queue/leaderboard", "LEADERBOARD_UPDATE", expected);
    verify(realtime, timeout(1_000)).sendToUser(onlineFriend, "/queue/leaderboard", "LEADERBOARD_UPDATE", expected);
    verify(realtime, never()).sendToUser(eq(offlineFriend), any(), any(), any());
  }

  @Test
  void stepsChangedDoesNothingWhenDisabledOrPreviousWeekOrUnshared() {
    UUID userId = UUID.randomUUID();
    UUID onlineFriend = UUID.randomUUID();
    when(onlineUsers.getUser(userId.toString())).thenReturn(mock(SimpUser.class));
    when(onlineUsers.getUser(onlineFriend.toString())).thenReturn(mock(SimpUser.class));
    when(friendships.findAcceptedFriendIds(userId)).thenReturn(List.of(onlineFriend));

    // Previous week date
    notifier.stepsChanged(userId, LocalDate.of(2026, 11, 15));
    // Unshared steps
    when(settings.findById(userId)).thenReturn(Optional.of(settings(userId, true, true, false)));
    notifier.stepsChanged(userId, LocalDate.of(2026, 11, 18));

    verify(realtime, after(100).never()).sendToUser(any(), any(), any(), any());

    // Feature disabled
    notifier.stop();
    notifier = createNotifier(false, Duration.ofMillis(10));
    notifier.start();
    when(settings.findById(userId)).thenReturn(Optional.of(settings(userId, true, true, true)));
    notifier.stepsChanged(userId, LocalDate.of(2026, 11, 18));

    verify(realtime, after(100).never()).sendToUser(any(), any(), any(), any());
  }

  @Test
  void sharingChangedFalseCancelsPendingUpdateAndNotifiesOnlineFriendsOnly() {
    notifier.stop();
    notifier = createNotifier(true, Duration.ofMillis(150));
    notifier.start();

    UUID userId = UUID.randomUUID();
    UUID onlineFriend = UUID.randomUUID();
    UUID offlineFriend = UUID.randomUUID();
    when(settings.findById(userId)).thenReturn(Optional.of(settings(userId, true, true, true)));
    when(friendships.findAcceptedFriendIds(userId)).thenReturn(List.of(onlineFriend, offlineFriend));
    when(onlineUsers.getUser(userId.toString())).thenReturn(mock(SimpUser.class));
    when(onlineUsers.getUser(onlineFriend.toString())).thenReturn(mock(SimpUser.class));
    when(onlineUsers.getUser(offlineFriend.toString())).thenReturn(null);

    notifier.changed(userId, LeaderboardMetric.POINTS);
    notifier.sharingChanged(userId, LeaderboardMetric.POINTS, false);

    verify(realtime).sendToUser(onlineFriend, "/queue/leaderboard", "LEADERBOARD_VISIBILITY_CHANGED",
        new LeaderboardVisibilityChange(LeaderboardMetric.POINTS, userId, false, null));
    verify(realtime, never()).sendToUser(eq(userId), any(), any(), any());
    verify(realtime, never()).sendToUser(eq(offlineFriend), any(), any(), any());
    verify(realtime, after(250).never()).sendToUser(any(), any(), eq("LEADERBOARD_UPDATE"), any());
  }

  @Test
  void sharingChangedTrueIncludesCurrentValueAndSkipsStepsWhenDisabled() {
    UUID userId = UUID.randomUUID();
    UUID onlineFriend = UUID.randomUUID();
    when(friendships.findAcceptedFriendIds(userId)).thenReturn(List.of(onlineFriend));
    when(onlineUsers.getUser(onlineFriend.toString())).thenReturn(mock(SimpUser.class));
    when(leaderboard.valueOf(userId, LeaderboardMetric.STREAK)).thenReturn(5L);

    notifier.sharingChanged(userId, LeaderboardMetric.STREAK, true);

    verify(realtime).sendToUser(onlineFriend, "/queue/leaderboard", "LEADERBOARD_VISIBILITY_CHANGED",
        new LeaderboardVisibilityChange(LeaderboardMetric.STREAK, userId, true, 5L));

    notifier.stop();
    notifier = createNotifier(false, Duration.ofMillis(10));
    notifier.start();
    notifier.sharingChanged(userId, LeaderboardMetric.STEPS, true);

    verify(leaderboard, never()).valueOf(userId, LeaderboardMetric.STEPS);
  }

  private LeaderboardChangeNotifier createNotifier(boolean stepsEnabled, Duration debounce) {
    GameProperties base = defaults();
    GameProperties properties = new GameProperties(
        base.dailyGoal(),
        base.streak(),
        new GameProperties.Leaderboard(base.leaderboard().zone(), stepsEnabled, debounce),
        base.friend(),
        base.search(),
        base.ws(),
        base.admin());
    return new LeaderboardChangeNotifier(
        leaderboard, friendships, settings, realtime, onlineUsers, properties, FIXED_CLOCK);
  }

  private static UserGameSettings settings(
      UUID userId, boolean shareStreak, boolean sharePoints, boolean shareSteps) {
    UserGameSettings s = new UserGameSettings();
    s.setUserId(userId);
    s.setShareStreak(shareStreak);
    s.setSharePoints(sharePoints);
    s.setShareSteps(shareSteps);
    return s;
  }
}
