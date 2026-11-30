package com.healthcare.kallo.dto.response.sys;

import com.healthcare.kallo.model.profile.enums.GoalType;
import com.healthcare.kallo.model.sys.enums.DevicePlatform;
import java.util.Map;

public record AdminNotificationAudienceEstimateResponse(
    long estimatedUsers,
    long estimatedPushDevices,
    boolean requiresConfirmation,
    Map<DevicePlatform, Long> byPlatform,
    Map<GoalType, Long> byGoal) {}
