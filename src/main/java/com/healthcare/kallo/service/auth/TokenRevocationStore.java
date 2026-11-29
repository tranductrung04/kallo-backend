package com.healthcare.kallo.service.auth;

import com.healthcare.kallo.config.JwtProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/** Stores per-user token revocation timestamps in Redis for immediate access-token invalidation. */
@Service
public class TokenRevocationStore {
  private static final Logger log = LoggerFactory.getLogger(TokenRevocationStore.class);
  private static final String KEY_PREFIX = "auth:revoked-before:";

  private final StringRedisTemplate redis;
  private final Duration accessTokenTtl;
  private final RedisAvailability availability;

  public TokenRevocationStore(StringRedisTemplate redis, JwtProperties jwtProperties) {
    this(redis, jwtProperties, null);
  }

  @Autowired
  public TokenRevocationStore(
      StringRedisTemplate redis, JwtProperties jwtProperties, RedisAvailability availability) {
    this.redis = redis;
    this.accessTokenTtl = Duration.ofMillis(Math.max(1000L, jwtProperties.accessExpiration()));
    this.availability = availability;
  }

  public void revokeBefore(UUID userId, Instant revokedAt) {
    if (userId == null || revokedAt == null) {
      return;
    }
    if (availability != null && !availability.isAvailable()) {
      return;
    }
    try {
      redis.opsForValue().set(key(userId), Long.toString(revokedAt.getEpochSecond()), accessTokenTtl);
    } catch (RuntimeException e) {
      if (availability != null) {
        availability.markUnavailable();
      }
      log.warn("Token revocation store unavailable; skipping Redis marker for user {}", userId, e);
    }
  }

  public boolean isRevoked(UUID userId, Instant issuedAt) {
    if (userId == null) {
      return false;
    }
    if (availability != null && !availability.isAvailable()) {
      return false;
    }
    try {
      String raw = redis.opsForValue().get(key(userId));
      if (raw == null || raw.isBlank()) {
        return false;
      }
      long revokedBeforeEpoch = Long.parseLong(raw.trim());
      return issuedAt == null || issuedAt.getEpochSecond() <= revokedBeforeEpoch;
    } catch (RuntimeException e) {
      if (availability != null) {
        availability.markUnavailable();
      }
      log.warn("Token revocation store unavailable; allowing token check for user {}", userId, e);
      return false;
    }
  }

  private static String key(UUID userId) {
    return KEY_PREFIX + userId;
  }
}
