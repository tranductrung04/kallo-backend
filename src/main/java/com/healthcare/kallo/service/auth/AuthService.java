package com.healthcare.kallo.service.auth;

import com.healthcare.kallo.dto.request.auth.LoginRequest;
import com.healthcare.kallo.dto.request.auth.RegisterRequest;
import com.healthcare.kallo.dto.response.auth.AuthResponse;
import java.util.UUID;

public interface AuthService {
  default AuthResponse register(RegisterRequest request) {
    return register(request, null);
  }

  AuthResponse register(RegisterRequest request, String deviceInfo);

  default AuthResponse login(LoginRequest request) {
    return login(request, null);
  }

  AuthResponse login(LoginRequest request, String deviceInfo);

  default AuthResponse loginWithGoogle(String idToken) {
    return loginWithGoogle(idToken, null);
  }

  AuthResponse loginWithGoogle(String idToken, String deviceInfo);

  default AuthResponse refresh(String refreshToken) {
    return refresh(refreshToken, null);
  }

  AuthResponse refresh(String refreshToken, String deviceInfo);

  void logout(String refreshToken, boolean allDevices);

  default AuthResponse changePassword(UUID userId, String currentPassword, String newPassword) {
    return changePassword(userId, currentPassword, newPassword, null);
  }

  AuthResponse changePassword(UUID userId, String currentPassword, String newPassword, String deviceInfo);

  AuthResponse verifyEmail(UUID userId, String code);
}
