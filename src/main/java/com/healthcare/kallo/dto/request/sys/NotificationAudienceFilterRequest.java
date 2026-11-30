package com.healthcare.kallo.dto.request.sys;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.healthcare.kallo.model.profile.enums.GoalType;
import com.healthcare.kallo.model.sys.enums.DevicePlatform;
import java.util.Set;

@JsonIgnoreProperties(ignoreUnknown = true)
public record NotificationAudienceFilterRequest(
    Set<DevicePlatform> platforms, Set<String> appVersions, Set<GoalType> goals) {}
