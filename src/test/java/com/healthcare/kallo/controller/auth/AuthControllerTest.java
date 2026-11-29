package com.healthcare.kallo.controller.auth;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.healthcare.kallo.controller.auth.AuthController;
import com.healthcare.kallo.dto.request.auth.LoginRequest;
import com.healthcare.kallo.dto.response.auth.AuthResponse;
import com.healthcare.kallo.dto.response.auth.UserSummary;
import com.healthcare.kallo.service.auth.AuthService;
import com.healthcare.kallo.service.auth.EmailVerificationService;
import com.healthcare.kallo.service.auth.PasswordResetService;
import com.healthcare.kallo.config.RateLimitTestConfig;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(value = AuthController.class, properties = "spring.profiles.active=test")
@org.springframework.context.annotation.Import(RateLimitTestConfig.class)
@AutoConfigureMockMvc(addFilters = false)
class AuthControllerTest {

  @Autowired private MockMvc mockMvc;

  @MockitoBean private AuthService authService;
  @MockitoBean private EmailVerificationService emailVerificationService;
  @MockitoBean private PasswordResetService passwordResetService;
  @MockitoBean private com.healthcare.kallo.service.auth.AuthRateLimiter authRateLimiter;

  @Test
  void registerRejectsInvalidPasswordWithFieldDetails() throws Exception {
    mockMvc
        .perform(
            post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"email":"not-an-email","password":"short","displayName":""}
                    """))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.success").value(false))
        .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.error.details.email").exists())
        .andExpect(jsonPath("$.error.details.password").exists());
  }

  @Test
  void passwordToStringIsRedacted() {
    LoginRequest request =
        new LoginRequest("user@example.com", "Password1");
    org.junit.jupiter.api.Assertions.assertFalse(request.toString().contains("Password1"));
  }

  @Test
  void registerReturnsCreatedAuthResponse() throws Exception {
    AuthResponse response =
        new AuthResponse(
            "access",
            "refresh",
            "Bearer",
            900,
            new UserSummary(UUID.randomUUID(), "user@example.com", "User", "USER"),
            false);
    when(authService.register(any(), any())).thenReturn(response);

    mockMvc
        .perform(
            post("/api/auth/register")
                .header("X-Device-Info", "Android 15; Pixel 8; Kallo 1.2.0")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"email":"user@example.com","password":"Password1","displayName":"User"}
                    """))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.success").value(true))
        .andExpect(jsonPath("$.data.accessToken").value("access"))
        .andExpect(jsonPath("$.data.user.email").value("user@example.com"));
    verify(authService).register(any(), eq("Android 15; Pixel 8; Kallo 1.2.0"));
  }

  @Test
  void googleLoginReturnsAuthResponse() throws Exception {
    AuthResponse response =
        new AuthResponse(
            "access",
            "refresh",
            "Bearer",
            900,
            new UserSummary(UUID.randomUUID(), "user@example.com", "User", "USER"),
            false,
            true);
    when(authService.loginWithGoogle(eq("google-id-token"), any())).thenReturn(response);

    mockMvc
        .perform(
            post("/api/auth/google")
                .header("User-Agent", "Mozilla/5.0")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"idToken\":\"google-id-token\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.isNewUser").value(true))
        .andExpect(jsonPath("$.data.user.email").value("user@example.com"));
    verify(authService).loginWithGoogle("google-id-token", "Mozilla/5.0");
  }

  @Test
  void changePasswordValidationUsesRequestFieldNames() throws Exception {
    String oversized = "A".repeat(73);
    mockMvc
        .perform(
            post("/api/auth/change-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"currentPassword\":\""
                        + oversized
                        + "\",\"newPassword\":\"NewPassword1\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.details.currentPassword").exists())
        .andExpect(jsonPath("$.error.details.currentPasswordWithinBcryptLimit").doesNotExist());
  }
}
