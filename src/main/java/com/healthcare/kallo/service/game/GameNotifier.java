package com.healthcare.kallo.service.game;

import com.healthcare.kallo.event.game.BadgeEarnedEvent;
import com.healthcare.kallo.event.game.FriendOvertakeEvent;

public interface GameNotifier {
  void badgeEarned(BadgeEarnedEvent event);

  void friendOvertaken(FriendOvertakeEvent event);
}
