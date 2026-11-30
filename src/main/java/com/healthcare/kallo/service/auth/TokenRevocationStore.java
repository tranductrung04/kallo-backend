package com.healthcare.kallo.service.auth;

import com.healthcare.kallo.config.JwtProperties;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Redis acceleration cache for user and session token revocations.
 *
 * <p>PostgreSQL (`users.status`, `users.tokens_valid_after`, `refresh_tokens.revoked_at`) remains
 * the source of truth when Redis is unavailable or lacks a cached marker.
 */
@Service
public class TokenRevocationStore {
  public enum CheckResult {
    VALID,
    REVOKED,
    UNVERIFIED
  }

  private static final Logger log = LoggerFactory.getLogger(TokenRevocationStore.class);
  private static final String USER_KEY_PREFIX = "auth:revoked-before:";
  private static final String SESSION_KEY_PREFIX = "auth:revoked-session:";
  private static final String NO_REVOCATION_MARKER = "NONE";
  private static final Duration NEGATIVE_CACHE_TTL = Duration.ofSeconds(30);

  private final StringRedisTemplate redis;
  private final Duration accessTokenTtl;
  private final RedisAvailability availability;
  private final Counter redisFailureCounter;

  public TokenRevocationStore(StringRedisTemplate redis, JwtProperties jwtProperties) {
    this(redis, jwtProperties, null, null);
  }

  public TokenRevocationStore(
      StringRedisTemplate redis, JwtProperties jwtProperties, RedisAvailability availability) {
    this(redis, jwtProperties, availability, null);
  }

  @Autowired
  public TokenRevocationStore(
      StringRedisTemplate redis,
      JwtProperties jwtProperties,
      RedisAvailability availability,
      ObjectProvider<MeterRegistry> meterRegistryProvider) {
    this.redis = redis;
    this.accessTokenTtl = Duration.ofMillis(Math.max(1000L, jwtProperties.accessExpiration()));
    this.availability = availability;
    MeterRegistry registry = meterRegistryProvider == null ? null : meterRegistryProvider.getIfAvailable();
    this.redisFailureCounter =
        registry == null
            ? null
            : Counter.builder("admin.token.revocation.redis.failure")
                .description("Failures writing or reading token revocation markers in Redis")
                .register(registry);
  }

  public void revokeBefore(UUID userId, Instant revokedAt) {
    if (userId == null || revokedAt == null) {
      return;
    }
    if (availability != null && !availability.isAvailable()) {
      recordRedisFailure("Token revocation store circuit open; failed to write Redis marker for user {}", userId, null);
      return;
    }
    try {
      redis
          .opsForValue()
          .set(userKey(userId), Long.toString(revokedAt.getEpochSecond()), accessTokenTtl);
    } catch (RuntimeException e) {
      if (availability != null) {
        availability.markUnavailable();
      }
      recordRedisFailure("Token revocation store unavailable; failed to write Redis marker for user {}", userId, e);
    }
  }

  public void revokeSession(UUID familyId) {
    if (familyId == null) {
      return;
    }
    if (availability != null && !availability.isAvailable()) {
      recordRedisFailure("Token revocation store circuit open; failed to write Redis session marker {}", familyId, null);
      return;
    }
    try {
      redis.opsForValue().set(sessionKey(familyId), "1", accessTokenTtl);
    } catch (RuntimeException e) {
      if (availability != null) {
        availability.markUnavailable();
      }
      recordRedisFailure("Token revocation store unavailable; failed to write Redis session marker {}", familyId, e);
    }
  }

  public CheckResult checkUserToken(UUID userId, Instant issuedAt) {
    if (userId == null) {
      return CheckResult.UNVERIFIED;
    }
    if (availability != null && !availability.isAvailable()) {
      return CheckResult.UNVERIFIED;
    }
    try {
      String raw = redis.opsForValue().get(userKey(userId));
      if (raw == null || raw.isBlank()) {
        return CheckResult.UNVERIFIED;
      }
      String trimmed = raw.trim();
      if (NO_REVOCATION_MARKER.equals(trimmed)) {
        return CheckResult.VALID;
      }
      long revokedBeforeEpoch = Long.parseLong(trimmed);
      if (issuedAt == null || issuedAt.getEpochSecond() <= revokedBeforeEpoch) {
        return CheckResult.REVOKED;
      }
      return CheckResult.VALID;
    } catch (RuntimeException e) {
      if (availability != null) {
        availability.markUnavailable();
      }
      log.warn("Token revocation store unavailable; falling back to DB for user {}", userId, e);
      return CheckResult.UNVERIFIED;
    }
  }

  public CheckResult checkSession(UUID familyId) {
    if (familyId == null) {
      return CheckResult.UNVERIFIED;
    }
    if (availability != null && !availability.isAvailable()) {
      return CheckResult.UNVERIFIED;
    }
    try {
      String raw = redis.opsForValue().get(sessionKey(familyId));
      if (raw == null || raw.isBlank()) {
        return CheckResult.UNVERIFIED;
      }
      String trimmed = raw.trim();
      if ("1".equals(trimmed)) {
        return CheckResult.REVOKED;
      }
      if ("0".equals(trimmed)) {
        return CheckResult.VALID;
      }
      return CheckResult.UNVERIFIED;
    } catch (RuntimeException e) {
      if (availability != null) {
        availability.markUnavailable();
      }
      log.warn("Token revocation store unavailable; falling back to DB for session {}", familyId, e);
      return CheckResult.UNVERIFIED;
    }
  }

  public void cacheActiveUser(UUID userId) {
    if (userId == null || (availability != null && !availability.isAvailable())) {
      return;
    }
    try {
      redis.opsForValue().setIfAbsent(userKey(userId), NO_REVOCATION_MARKER, NEGATIVE_CACHE_TTL);
    } catch (RuntimeException e) {
      if (availability != null) {
        availability.markUnavailable();
      }
      log.debug("Unable to cache active user state in Redis for {}", userId, e);
    }
  }

  public void cacheTokensValidAfter(UUID userId, Instant tokensValidAfter) {
    if (userId == null || tokensValidAfter == null || (availability != null && !availability.isAvailable())) {
      return;
    }
    try {
      redis
          .opsForValue()
          .set(userKey(userId), Long.toString(tokensValidAfter.getEpochSecond()), accessTokenTtl);
    } catch (RuntimeException e) {
      if (availability != null) {
        availability.markUnavailable();
      }
      log.debug("Unable to cache tokensValidAfter in Redis for {}", userId, e);
    }
  }

  public void cacheActiveSession(UUID familyId) {
    if (familyId == null || (availability != null && !availability.isAvailable())) {
      return;
    }
    try {
      redis.opsForValue().setIfAbsent(sessionKey(familyId), "0", NEGATIVE_CACHE_TTL);
    } catch (RuntimeException e) {
      if (availability != null) {
        availability.markUnavailable();
      }
      log.debug("Unable to cache active session state in Redis for {}", familyId, e);
    }
  }

  public boolean isRevoked(UUID userId, Instant issuedAt) {
    return checkUserToken(userId, issuedAt) == CheckResult.REVOKED;
  }

  private void recordRedisFailure(String message, UUID id, RuntimeException error) {
    if (redisFailureCounter != null) {
      redisFailureCounter.increment();
    }
    if (error == null) {
      log.error(message, id);
    } else {
      log.error(message, id, error);
    }
  }

  private static String userKey(UUID userId) {
    return USER_KEY_PREFIX + userId;
  }

  private static String sessionKey(UUID familyId) {
    return SESSION_KEY_PREFIX + familyId;
  }
}
