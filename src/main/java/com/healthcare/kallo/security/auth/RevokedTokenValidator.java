package com.healthcare.kallo.security.auth;

import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.repository.auth.RefreshTokenRepository;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.service.auth.TokenRevocationStore;
import com.healthcare.kallo.service.auth.TokenRevocationStore.CheckResult;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Rejects access tokens revoked at the user or session level.
 *
 * <p>Uses Redis as a fast cache and falls back to PostgreSQL (`users.status`,
 * `users.tokens_valid_after`, and `refresh_tokens.revoked_at`) whenever Redis is unavailable or
 * has no cached entry.
 */
@Component
public class RevokedTokenValidator implements OAuth2TokenValidator<Jwt> {
  private static final OAuth2Error REVOKED_TOKEN =
      new OAuth2Error("invalid_token", "Access token has been revoked", null);
  private static final OAuth2Error INVALID_SUBJECT =
      new OAuth2Error("invalid_token", "Invalid token subject", null);
  private static final OAuth2Error INVALID_SESSION =
      new OAuth2Error("invalid_token", "Invalid session identifier", null);

  private final TokenRevocationStore revocationStore;
  private final UserRepository users;
  private final RefreshTokenRepository refreshTokens;
  private final Clock clock;

  public RevokedTokenValidator(TokenRevocationStore revocationStore) {
    this(revocationStore, null, null, Clock.systemUTC());
  }

  @Autowired
  public RevokedTokenValidator(
      TokenRevocationStore revocationStore,
      UserRepository users,
      RefreshTokenRepository refreshTokens,
      Clock clock) {
    this.revocationStore = revocationStore;
    this.users = users;
    this.refreshTokens = refreshTokens;
    this.clock = clock;
  }

  @Override
  public OAuth2TokenValidatorResult validate(Jwt jwt) {
    UUID userId;
    try {
      userId = UUID.fromString(jwt.getSubject());
    } catch (RuntimeException e) {
      return OAuth2TokenValidatorResult.failure(INVALID_SUBJECT);
    }

    Instant issuedAt = jwt.getIssuedAt();
    CheckResult userResult = revocationStore.checkUserToken(userId, issuedAt);
    if (userResult == CheckResult.REVOKED) {
      return OAuth2TokenValidatorResult.failure(REVOKED_TOKEN);
    }
    if (userResult == CheckResult.UNVERIFIED && !verifyUserInDatabase(userId, issuedAt)) {
      return OAuth2TokenValidatorResult.failure(REVOKED_TOKEN);
    }

    String sidRaw = jwt.getClaimAsString("sid");
    if (sidRaw != null && !sidRaw.isBlank()) {
      UUID familyId;
      try {
        familyId = UUID.fromString(sidRaw);
      } catch (RuntimeException e) {
        return OAuth2TokenValidatorResult.failure(INVALID_SESSION);
      }
      CheckResult sessionResult = revocationStore.checkSession(familyId);
      if (sessionResult == CheckResult.REVOKED) {
        return OAuth2TokenValidatorResult.failure(REVOKED_TOKEN);
      }
      if (sessionResult == CheckResult.UNVERIFIED && !verifySessionInDatabase(familyId)) {
        return OAuth2TokenValidatorResult.failure(REVOKED_TOKEN);
      }
    }

    return OAuth2TokenValidatorResult.success();
  }

  private boolean verifyUserInDatabase(UUID userId, Instant issuedAt) {
    if (users == null) {
      return true;
    }
    var validityOpt = users.findTokenValidityById(userId);
    if (validityOpt.isEmpty()) {
      revocationStore.cacheActiveUser(userId);
      return true;
    }
    UserRepository.TokenValidity validity = validityOpt.get();
    if (validity.getStatus() == UserStatus.DISABLED) {
      Instant marker =
          validity.getTokensValidAfter() != null ? validity.getTokensValidAfter() : Instant.now(clock);
      revocationStore.revokeBefore(userId, marker);
      return false;
    }
    Instant validAfter = validity.getTokensValidAfter();
    if (validAfter != null) {
      revocationStore.cacheTokensValidAfter(userId, validAfter);
      return issuedAt != null && issuedAt.getEpochSecond() > validAfter.getEpochSecond();
    }
    revocationStore.cacheActiveUser(userId);
    return true;
  }

  private boolean verifySessionInDatabase(UUID familyId) {
    if (refreshTokens == null) {
      return true;
    }
    boolean active =
        refreshTokens.existsByFamilyIdAndRevokedAtIsNullAndExpiresAtAfter(
            familyId, Instant.now(clock));
    if (!active) {
      revocationStore.revokeSession(familyId);
      return false;
    }
    revocationStore.cacheActiveSession(familyId);
    return true;
  }
}
