package com.healthcare.kallo.security.auth;

import com.healthcare.kallo.service.auth.TokenRevocationStore;
import java.util.UUID;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/** Rejects access tokens issued at or before a user's Redis revocation milestone. */
@Component
public class RevokedTokenValidator implements OAuth2TokenValidator<Jwt> {
  private static final OAuth2Error REVOKED_TOKEN =
      new OAuth2Error("invalid_token", "Access token has been revoked", null);
  private static final OAuth2Error INVALID_SUBJECT =
      new OAuth2Error("invalid_token", "Invalid token subject", null);

  private final TokenRevocationStore revocationStore;

  public RevokedTokenValidator(TokenRevocationStore revocationStore) {
    this.revocationStore = revocationStore;
  }

  @Override
  public OAuth2TokenValidatorResult validate(Jwt jwt) {
    UUID userId;
    try {
      userId = UUID.fromString(jwt.getSubject());
    } catch (RuntimeException e) {
      return OAuth2TokenValidatorResult.failure(INVALID_SUBJECT);
    }
    if (revocationStore.isRevoked(userId, jwt.getIssuedAt())) {
      return OAuth2TokenValidatorResult.failure(REVOKED_TOKEN);
    }
    return OAuth2TokenValidatorResult.success();
  }
}
