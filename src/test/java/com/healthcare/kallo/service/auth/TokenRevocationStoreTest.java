package com.healthcare.kallo.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.healthcare.kallo.config.JwtProperties;
import com.healthcare.kallo.security.auth.RevokedTokenValidator;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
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
  void validatorRejectsRevokedJwtAndAllowsFreshJwtAndFailsOpenOnRedisError() {
    StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    ValueOperations<String, String> ops = mock(ValueOperations.class);
    when(redis.opsForValue()).thenReturn(ops);
    JwtProperties props = new JwtProperties("secret-secret-secret-secret-1234", 900_000, 604_800_000, 3000);
    TokenRevocationStore store = new TokenRevocationStore(redis, props);
    RevokedTokenValidator validator = new RevokedTokenValidator(store);
    UUID userId = UUID.randomUUID();

    Jwt revokedJwt =
        Jwt.withTokenValue("t1")
            .header("alg", "HS256")
            .subject(userId.toString())
            .issuedAt(Instant.ofEpochSecond(1_700_000_100L))
            .expiresAt(Instant.ofEpochSecond(1_700_001_000L))
            .build();
    when(ops.get("auth:revoked-before:" + userId)).thenReturn("1700000100");
    assertThat(validator.validate(revokedJwt).hasErrors()).isTrue();

    Jwt freshJwt =
        Jwt.withTokenValue("t2")
            .header("alg", "HS256")
            .subject(userId.toString())
            .issuedAt(Instant.ofEpochSecond(1_700_000_101L))
            .expiresAt(Instant.ofEpochSecond(1_700_001_000L))
            .build();
    assertThat(validator.validate(freshJwt).hasErrors()).isFalse();

    when(ops.get("auth:revoked-before:" + userId)).thenThrow(new IllegalStateException("redis down"));
    assertThat(validator.validate(revokedJwt).hasErrors()).isFalse();
  }
}
