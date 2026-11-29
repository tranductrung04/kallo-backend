package com.healthcare.kallo.dto.response.admin;

import com.healthcare.kallo.model.sys.enums.DevicePlatform;
import java.time.Instant;
import java.util.UUID;

public record AdminDeviceResponse(
    UUID id,
    DevicePlatform platform,
    String locale,
    String appVersion,
    Instant lastSeenAt,
    Instant createdAt,
    String tokenSuffix) {}
