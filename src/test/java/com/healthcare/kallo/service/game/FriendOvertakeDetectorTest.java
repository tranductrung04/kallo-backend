package com.healthcare.kallo.service.game;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.healthcare.kallo.event.game.FriendOvertakeEvent;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.model.game.UserGameSettings;
import com.healthcare.kallo.model.game.enums.LeaderboardMetric;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.game.FriendshipRepository;
import com.healthcare.kallo.repository.game.PointTransactionRepository;
import com.healthcare.kallo.repository.game.UserGameSettingsRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FriendOvertakeDetectorTest {
  private final FriendshipRepository friendships = mock(FriendshipRepository.class);
  private final UserRepository users = mock(UserRepository.class);
  private final UserGameSettingsRepository settings = mock(UserGameSettingsRepository.class);
  private final PointTransactionRepository points = mock(PointTransactionRepository.class);
  private final GameNotifier notifier = mock(GameNotifier.class);
  private final FriendOvertakeDetector detector =
      new FriendOvertakeDetector(friendships, users, settings, points, notifier);

  @Test
  void notifiesOnlyActiveOvertakenFriendsIncludingZeroPointFriendsWithoutTransactions() {
    UUID overtakerId = UUID.randomUUID();
    UUID zeroFriendId = UUID.randomUUID();
    UUID overtakenFriendId = UUID.randomUUID();
    UUID tiedFriendId = UUID.randomUUID();
    UUID higherFriendId = UUID.randomUUID();
    UUID disabledFriendId = UUID.randomUUID();

    User overtaker = user(overtakerId, "trung", UserStatus.ACTIVE);
    User zeroFriend = user(zeroFriendId, "Zero", UserStatus.ACTIVE);
    User overtakenFriend = user(overtakenFriendId, "An Khong", UserStatus.ACTIVE);
    User tiedFriend = user(tiedFriendId, "Tie", UserStatus.ACTIVE);
    User higherFriend = user(higherFriendId, "Leader", UserStatus.ACTIVE);
    User disabledFriend = user(disabledFriendId, "Disabled", UserStatus.DISABLED);

    when(users.findById(overtakerId)).thenReturn(Optional.of(overtaker));
    when(settings.findById(overtakerId)).thenReturn(Optional.of(settings(overtakerId, true)));
    when(friendships.findAcceptedFriendIds(overtakerId))
        .thenReturn(List.of(zeroFriendId, overtakenFriendId, tiedFriendId, higherFriendId, disabledFriendId));
    when(users.findByIdIn(any()))
        .thenReturn(List.of(zeroFriend, overtakenFriend, tiedFriend, higherFriend, disabledFriend));
    var overtakenSum = sum(overtakenFriendId, 15L);
    var tiedSum = sum(tiedFriendId, 20L);
    var higherSum = sum(higherFriendId, 30L);
    when(points.sumAllByUsers(any())).thenReturn(List.of(overtakenSum, tiedSum, higherSum));

    detector.detectAndNotify(overtakerId, 0L, 20L);

    verify(notifier).friendOvertaken(new FriendOvertakeEvent(
        zeroFriendId, overtakerId, "trung", LeaderboardMetric.POINTS, 20L, 0L));
    verify(notifier).friendOvertaken(new FriendOvertakeEvent(
        overtakenFriendId, overtakerId, "trung", LeaderboardMetric.POINTS, 20L, 15L));
    verify(notifier, never()).friendOvertaken(new FriendOvertakeEvent(
        tiedFriendId, overtakerId, "trung", LeaderboardMetric.POINTS, 20L, 20L));
    verify(notifier, never()).friendOvertaken(new FriendOvertakeEvent(
        higherFriendId, overtakerId, "trung", LeaderboardMetric.POINTS, 20L, 30L));
    verify(notifier, never()).friendOvertaken(new FriendOvertakeEvent(
        disabledFriendId, overtakerId, "trung", LeaderboardMetric.POINTS, 20L, 0L));
  }

  @Test
  void skipsWhenOvertakerUnsharedOrDisabledOrPointsDidNotAdvancePastAnyone() {
    UUID overtakerId = UUID.randomUUID();
    UUID friendId = UUID.randomUUID();

    // Overtaker unshared
    when(users.findById(overtakerId)).thenReturn(Optional.of(user(overtakerId, "trung", UserStatus.ACTIVE)));
    when(settings.findById(overtakerId)).thenReturn(Optional.of(settings(overtakerId, false)));
    detector.detectAndNotify(overtakerId, 0L, 20L);
    verify(notifier, never()).friendOvertaken(any());

    // Overtaker disabled
    when(users.findById(overtakerId)).thenReturn(Optional.of(user(overtakerId, "trung", UserStatus.DISABLED)));
    when(settings.findById(overtakerId)).thenReturn(Optional.of(settings(overtakerId, true)));
    detector.detectAndNotify(overtakerId, 0L, 20L);
    verify(notifier, never()).friendOvertaken(any());

    // Friend strictly below previousPoints (10 < 15) is already behind and not overtaken again
    when(users.findById(overtakerId)).thenReturn(Optional.of(user(overtakerId, "trung", UserStatus.ACTIVE)));
    when(friendships.findAcceptedFriendIds(overtakerId)).thenReturn(List.of(friendId));
    when(users.findByIdIn(any())).thenReturn(List.of(user(friendId, "An", UserStatus.ACTIVE)));
    var friendSum = sum(friendId, 10L);
    when(points.sumAllByUsers(any())).thenReturn(List.of(friendSum));
    detector.detectAndNotify(overtakerId, 15L, 25L);
    verify(notifier, never()).friendOvertaken(any());
  }

  @Test
  void failureNotifyingOneFriendDoesNotStopOthers() {
    UUID overtakerId = UUID.randomUUID();
    UUID firstFriend = UUID.randomUUID();
    UUID secondFriend = UUID.randomUUID();
    when(users.findById(overtakerId)).thenReturn(Optional.of(user(overtakerId, "trung", UserStatus.ACTIVE)));
    when(settings.findById(overtakerId)).thenReturn(Optional.empty());
    when(friendships.findAcceptedFriendIds(overtakerId)).thenReturn(List.of(firstFriend, secondFriend));
    when(users.findByIdIn(any())).thenReturn(List.of(
        user(firstFriend, "A", UserStatus.ACTIVE),
        user(secondFriend, "B", UserStatus.ACTIVE)));
    var firstSum = sum(firstFriend, 10L);
    var secondSum = sum(secondFriend, 12L);
    when(points.sumAllByUsers(any())).thenReturn(List.of(firstSum, secondSum));

    FriendOvertakeEvent firstEvent = new FriendOvertakeEvent(
        firstFriend, overtakerId, "trung", LeaderboardMetric.POINTS, 20L, 10L);
    FriendOvertakeEvent secondEvent = new FriendOvertakeEvent(
        secondFriend, overtakerId, "trung", LeaderboardMetric.POINTS, 20L, 12L);
    doThrow(new IllegalStateException("push failed")).when(notifier).friendOvertaken(firstEvent);

    detector.detectAndNotify(overtakerId, 5L, 20L);

    verify(notifier).friendOvertaken(secondEvent);
  }

  private static User user(UUID id, String displayName, UserStatus status) {
    User user = new User();
    user.setId(id);
    user.setDisplayName(displayName);
    user.setStatus(status);
    return user;
  }

  private static UserGameSettings settings(UUID userId, boolean sharePoints) {
    UserGameSettings settings = new UserGameSettings();
    settings.setUserId(userId);
    settings.setSharePoints(sharePoints);
    return settings;
  }

  private static PointTransactionRepository.PointSum sum(UUID userId, long value) {
    PointTransactionRepository.PointSum sum = mock(PointTransactionRepository.PointSum.class);
    when(sum.getUserId()).thenReturn(userId);
    when(sum.getPoints()).thenReturn(value);
    return sum;
  }
}
