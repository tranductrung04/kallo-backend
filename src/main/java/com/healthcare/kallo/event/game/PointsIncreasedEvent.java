package com.healthcare.kallo.event.game;

import java.util.UUID;

public record PointsIncreasedEvent(UUID userId, long previousPoints, long newPoints) {}
