package com.healthcare.kallo.security.auth;

import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.repository.auth.UserRepository;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

/** Verifies admin privileges directly against the database for admin and actuator routes. */
@Component
public class ActiveAdminAuthorizationManager
    implements AuthorizationManager<RequestAuthorizationContext> {
  private final UserRepository users;

  public ActiveAdminAuthorizationManager(UserRepository users) {
    this.users = users;
  }

  @Override
  public AuthorizationDecision authorize(
      Supplier<? extends Authentication> authentication, RequestAuthorizationContext context) {
    Authentication auth = authentication.get();
    if (auth == null || !auth.isAuthenticated()) {
      return new AuthorizationDecision(false);
    }
    if (!(auth.getPrincipal() instanceof Jwt jwt)) {
      return new AuthorizationDecision(false);
    }
    UUID userId;
    try {
      userId = UUID.fromString(jwt.getSubject());
    } catch (RuntimeException e) {
      return new AuthorizationDecision(false);
    }
    boolean activeAdmin =
        users
            .findById(userId)
            .map(
                user ->
                    user.getRole() == Role.ADMIN
                        && user.getStatus() == UserStatus.ACTIVE
                        && user.isEmailVerified())
            .orElse(false);
    return new AuthorizationDecision(activeAdmin);
  }
}
