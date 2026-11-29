package com.healthcare.kallo.service.auth;

import com.healthcare.kallo.model.auth.User;

import java.util.UUID;

public interface TokenService {
  default TokenPair issue(User user) {
    return issue(user, null);
  }

  TokenPair issue(User user, String deviceInfo);

  String issueAccessToken(User user);

  default TokenPair rotate(String refreshToken) {
    return rotate(refreshToken, null);
  }

  TokenPair rotate(String refreshToken, String deviceInfo);

  void revoke(String refreshToken);

  void revokeAll(User user);

  void revokeAllByToken(String refreshToken);

  long accessTokenLifetimeSeconds();

  record TokenPair(UUID userId, String accessToken, String refreshToken) {}
}
