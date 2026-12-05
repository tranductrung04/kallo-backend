package com.healthcare.kallo.event.game;

import com.healthcare.kallo.model.game.enums.LeaderboardMetric;
import java.util.UUID;

public record FriendOvertakeEvent(
    UUID victimId,
    UUID overtakerId,
    String overtakerDisplayName,
    LeaderboardMetric metric,
    long overtakerValue,
    long victimValue) {}
