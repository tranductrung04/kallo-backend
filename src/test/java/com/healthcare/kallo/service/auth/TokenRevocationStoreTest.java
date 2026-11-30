package com.healthcare.kallo.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.healthcare.kallo.config.JwtProperties;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.repository.auth.RefreshTokenRepository;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.security.auth.RevokedTokenValidator;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.oauth2.jwt.Jwt;

class TokenRevocationStoreTest {
  @Test
  void revokeBeforeStoresEpochSecondsWithAccessTokenTtlAndRejectsOlderOrEqualIat() {
    StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    ValueOperations<String, String> ops = mock(ValueOperations.class);
    when(redis.opsForValue()).thenReturn(ops);
    JwtProperties props = new JwtProperties("secret-secret-secret-secret-1234", 900_000, 604_800_000, 3000);
    TokenRevocationStore store = new TokenRevocationStore(redis, props);
    UUID userId = UUID.randomUUID();
    Instant revokedAt = Instant.ofEpochSecond(1_700_000_100L);

    store.revokeBefore(userId, revokedAt);

    verify(ops).set("auth:revoked-before:" + userId, "1700000100", Duration.ofMillis(900_000));

    when(ops.get("auth:revoked-before:" + userId)).thenReturn("1700000100");
    assertThat(store.isRevoked(userId, Instant.ofEpochSecond(1_700_000_100L))).isTrue();
    assertThat(store.isRevoked(userId, Instant.ofEpochSecond(1_700_000_099L))).isTrue();
    assertThat(store.isRevoked(userId, Instant.ofEpochSecond(1_700_000_101L))).isFalse();
  }

  @Test
  void validatorFallsBackToDatabaseWhenRedisUnavailableAndTracksFailureMetric() {
    StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    ValueOperations<String, String> ops = mock(ValueOperations.class);
    when(redis.opsForValue()).thenReturn(ops);
    when(ops.get(anyString())).thenThrow(new IllegalStateException("redis down"));
    doThrow(new IllegalStateException("redis down")).when(ops).set(anyString(), anyString(), any(Duration.class));

    SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    @SuppressWarnings("unchecked")
    ObjectProvider<io.micrometer.core.instrument.MeterRegistry> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(meterRegistry);

    JwtProperties props = new JwtProperties("secret-secret-secret-secret-1234", 900_000, 604_800_000, 3000);
    Instant now = Instant.ofEpochSecond(1_700_000_200L);
    Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    TokenRevocationStore store =
        new TokenRevocationStore(redis, props, new RedisAvailability(clock), provider);

    UserRepository users = mock(UserRepository.class);
    RefreshTokenRepository refreshTokens = mock(RefreshTokenRepository.class);
    RevokedTokenValidator validator = new RevokedTokenValidator(store, users, refreshTokens, clock);

    UUID disabledUserId = UUID.randomUUID();
    store.revokeBefore(disabledUserId, now);
    assertThat(meterRegistry.counter("admin.token.revocation.redis.failure").count()).isEqualTo(1.0);

    UserRepository.TokenValidity disabledValidity = mock(UserRepository.TokenValidity.class);
    when(disabledValidity.getStatus()).thenReturn(UserStatus.DISABLED);
    when(disabledValidity.getTokensValidAfter()).thenReturn(Instant.ofEpochSecond(1_700_000_100L));
    when(users.findTokenValidityById(disabledUserId)).thenReturn(Optional.of(disabledValidity));

    Jwt disabledJwt =
        Jwt.withTokenValue("t1")
            .header("alg", "HS256")
            .subject(disabledUserId.toString())
            .issuedAt(Instant.ofEpochSecond(1_700_000_150L))
            .expiresAt(Instant.ofEpochSecond(1_700_001_000L))
            .build();
    assertThat(validator.validate(disabledJwt).hasErrors()).isTrue();

    // Active user with revoked session sid falls back to refresh_tokens DB
    UUID activeUserId = UUID.randomUUID();
    UUID revokedSid = UUID.randomUUID();
    UserRepository.TokenValidity activeValidity = mock(UserRepository.TokenValidity.class);
    when(activeValidity.getStatus()).thenReturn(UserStatus.ACTIVE);
    when(activeValidity.getTokensValidAfter()).thenReturn(null);
    when(users.findTokenValidityById(activeUserId)).thenReturn(Optional.of(activeValidity));
    when(refreshTokens.existsByFamilyIdAndRevokedAtIsNullAndExpiresAtAfter(revokedSid, now))
        .thenReturn(false);

    Jwt revokedSessionJwt =
        Jwt.withTokenValue("t2")
            .header("alg", "HS256")
            .subject(activeUserId.toString())
            .claim("sid", revokedSid.toString())
            .issuedAt(Instant.ofEpochSecond(1_700_000_150L))
            .expiresAt(Instant.ofEpochSecond(1_700_001_000L))
            .build();
    assertThat(validator.validate(revokedSessionJwt).hasErrors()).isTrue();
  }
}
