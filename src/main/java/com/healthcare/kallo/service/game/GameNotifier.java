package com.healthcare.kallo.service.game;

import com.healthcare.kallo.event.game.BadgeEarnedEvent;

public interface GameNotifier {
  void badgeEarned(BadgeEarnedEvent event);
}
