package com.healthcare.kallo.dto.response.sys;

import com.healthcare.kallo.model.profile.enums.GoalType;
import com.healthcare.kallo.model.sys.enums.DevicePlatform;
import java.util.List;

public record AdminNotificationAudienceOptionsResponse(
    List<DevicePlatform> platforms,
    List<String> appVersions,
    List<GoalType> goals,
    boolean broadcastEnabled,
    int largeAudienceConfirmationThreshold) {}
