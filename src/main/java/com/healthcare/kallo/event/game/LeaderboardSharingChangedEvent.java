package com.healthcare.kallo.event.game;

import com.healthcare.kallo.model.game.enums.LeaderboardMetric;
import java.util.UUID;

public record LeaderboardSharingChangedEvent(UUID userId, LeaderboardMetric metric, boolean visible) {}
