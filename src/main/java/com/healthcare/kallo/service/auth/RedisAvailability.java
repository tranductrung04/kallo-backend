package com.healthcare.kallo.service.auth;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Short-lived circuit state so multiple Redis-backed filters fail open together when Redis is down. */
@Component
public class RedisAvailability {
  private static final Duration DEFAULT_COOLDOWN = Duration.ofSeconds(5);

  private final Clock clock;
  private final long cooldownMillis;
  private final AtomicLong unavailableUntilMillis = new AtomicLong();

  @Autowired
  public RedisAvailability(Clock clock) {
    this(clock, DEFAULT_COOLDOWN);
  }

  public RedisAvailability(Clock clock, Duration cooldown) {
    this.clock = clock;
    this.cooldownMillis = Math.max(100L, cooldown.toMillis());
  }

  public boolean isAvailable() {
    return clock.millis() >= unavailableUntilMillis.get();
  }

  public void markUnavailable() {
    long nextUntil = clock.millis() + cooldownMillis;
    unavailableUntilMillis.accumulateAndGet(nextUntil, Math::max);
  }
}
