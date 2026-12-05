package com.healthcare.kallo.service.game;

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
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class FriendOvertakeDetector {
  private static final Logger log = LoggerFactory.getLogger(FriendOvertakeDetector.class);

  private final FriendshipRepository friendships;
  private final UserRepository users;
  private final UserGameSettingsRepository settings;
  private final PointTransactionRepository points;
  private final GameNotifier notifier;

  public FriendOvertakeDetector(
      FriendshipRepository friendships,
      UserRepository users,
      UserGameSettingsRepository settings,
      PointTransactionRepository points,
      GameNotifier notifier) {
    this.friendships = friendships;
    this.users = users;
    this.settings = settings;
    this.points = points;
    this.notifier = notifier;
  }

  public void detectAndNotify(UUID overtakerId, long previousPoints, long newPoints) {
    if (overtakerId == null || newPoints <= previousPoints) return;
    User overtaker = users.findById(overtakerId).orElse(null);
    if (overtaker == null || overtaker.getStatus() != UserStatus.ACTIVE) return;
    UserGameSettings overtakerSettings = settings.findById(overtakerId).orElse(null);
    if (overtakerSettings != null && !overtakerSettings.isSharePoints()) return;

    List<UUID> friendIds = friendships.findAcceptedFriendIds(overtakerId);
    if (friendIds.isEmpty()) return;

    List<User> activeFriends = users.findByIdIn(friendIds).stream()
        .filter(user -> user.getStatus() == UserStatus.ACTIVE)
        .toList();
    if (activeFriends.isEmpty()) return;

    List<UUID> activeFriendIds = activeFriends.stream().map(User::getId).toList();
    Map<UUID, Long> friendPoints = points.sumAllByUsers(activeFriendIds).stream()
        .collect(Collectors.toMap(
            PointTransactionRepository.PointSum::getUserId,
            value -> value.getPoints() == null ? 0L : Math.max(0L, value.getPoints())));

    for (User friend : activeFriends) {
      long victimPoints = friendPoints.getOrDefault(friend.getId(), 0L);
      if (victimPoints >= previousPoints && victimPoints < newPoints) {
        try {
          notifier.friendOvertaken(new FriendOvertakeEvent(
              friend.getId(),
              overtakerId,
              overtaker.getDisplayName(),
              LeaderboardMetric.POINTS,
              newPoints,
              victimPoints));
        } catch (RuntimeException exception) {
          log.warn("Failed to notify overtake of {} by {}", friend.getId(), overtakerId, exception);
        }
      }
    }
  }
}
