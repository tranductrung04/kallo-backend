package com.healthcare.kallo.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties("app.notification.admin")
@Validated
public record AdminNotificationProperties(
    boolean broadcastEnabled,
    @Min(1) @Max(1_000_000) int largeAudienceConfirmationThreshold,
    @Min(1) @Max(500) int batchSize,
    @NotNull Duration schedulerInterval) {
  public AdminNotificationProperties {
    if (largeAudienceConfirmationThreshold <= 0) {
      largeAudienceConfirmationThreshold = 500;
    }
    if (batchSize <= 0) {
      batchSize = 50;
    }
    if (schedulerInterval == null || schedulerInterval.isZero() || schedulerInterval.isNegative()) {
      schedulerInterval = Duration.ofSeconds(15);
    }
  }
}
