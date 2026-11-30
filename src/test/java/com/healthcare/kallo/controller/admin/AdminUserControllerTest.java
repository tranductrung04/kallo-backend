package com.healthcare.kallo.controller.admin;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.config.GoogleProperties;
import com.healthcare.kallo.config.JwtProperties;
import com.healthcare.kallo.config.RateLimitTestConfig;
import com.healthcare.kallo.config.SecurityConfig;
import com.healthcare.kallo.dto.response.admin.AdminUserDetail;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.AuthProvider;
import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.security.auth.ActiveAdminAuthorizationManager;
import com.healthcare.kallo.security.auth.CustomAccessDeniedHandler;
import com.healthcare.kallo.security.auth.CustomAuthenticationEntryPoint;
import com.healthcare.kallo.security.auth.RevokedTokenValidator;
import com.healthcare.kallo.service.admin.AdminAuditService;
import com.healthcare.kallo.service.admin.AdminUserCommandService;
import com.healthcare.kallo.service.admin.AdminUserQueryService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@WebMvcTest(
    value = {AdminUserController.class, AdminAuditLogController.class},
    properties = "spring.profiles.active=test")
@AutoConfigureMockMvc
@Import({
  SecurityConfig.class,
  ActiveAdminAuthorizationManager.class,
  CustomAuthenticationEntryPoint.class,
  CustomAccessDeniedHandler.class,
  AdminUserControllerTest.TestBeans.class,
  RateLimitTestConfig.class
})
class AdminUserControllerTest {
  @Autowired private MockMvc mockMvc;

  @MockitoBean private AdminUserQueryService queryService;
  @MockitoBean private AdminUserCommandService commandService;
  @MockitoBean private AdminAuditService auditService;
  @MockitoBean private UserRepository userRepository;
  @MockitoBean private RevokedTokenValidator revokedTokenValidator;

  private UUID adminId;

  @BeforeEach
  void setUp() {
    adminId = UUID.randomUUID();
    User admin = new User();
    admin.setId(adminId);
    admin.setRole(Role.ADMIN);
    admin.setStatus(UserStatus.ACTIVE);
    admin.setEmailVerified(true);
    when(userRepository.findById(adminId)).thenReturn(Optional.of(admin));
  }

  @Test
  void enforcesAuthenticationAndActiveVerifiedAdminFromDatabase() throws Exception {
    mockMvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());

    mockMvc
        .perform(
            get("/api/admin/users")
                .with(
                    jwt()
                        .jwt(j -> j.subject(adminId.toString()).claim("role", "USER").claim("email_verified", true))
                        .authorities(new SimpleGrantedAuthority("ROLE_USER"))))
        .andExpect(status().isForbidden());

    mockMvc
        .perform(
            get("/api/admin/users")
                .with(
                    jwt()
                        .jwt(j -> j.subject(adminId.toString()).claim("role", "ADMIN").claim("email_verified", false))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
        .andExpect(status().isForbidden());

    // Simulate admin downgraded in DB while still holding an old ADMIN JWT
    User downgraded = new User();
    downgraded.setId(adminId);
    downgraded.setRole(Role.USER);
    downgraded.setStatus(UserStatus.ACTIVE);
    downgraded.setEmailVerified(true);
    when(userRepository.findById(adminId)).thenReturn(Optional.of(downgraded));

    mockMvc
        .perform(
            get("/api/admin/users")
                .with(
                    jwt()
                        .jwt(j -> j.subject(adminId.toString()).claim("role", "ADMIN").claim("email_verified", true))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
        .andExpect(status().isForbidden());
  }

  @Test
  void activeAdminCanCallAllEndpointsAndValidationIsEnforced() throws Exception {
    when(queryService.listUsers(any(), any(), any(), any(), any(), any(), any(), any(), eq(0), eq(20), eq("createdAt,desc")))
        .thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));

    mockMvc
        .perform(
            get("/api/admin/users")
                .with(
                    jwt()
                        .jwt(j -> j.subject(adminId.toString()).claim("role", "ADMIN").claim("email_verified", true))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.success").value(true));

    UUID targetId = UUID.randomUUID();
    mockMvc
        .perform(
            patch("/api/admin/users/{id}/status", targetId)
                .with(
                    jwt()
                        .jwt(j -> j.subject(adminId.toString()).claim("role", "ADMIN").claim("email_verified", true))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"DISABLED\",\"reason\":\"abc\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

    AdminUserDetail detail =
        new AdminUserDetail(
            targetId,
            "user@example.com",
            "User",
            Role.USER,
            UserStatus.DISABLED,
            true,
            AuthProvider.LOCAL,
            false,
            true,
            null,
            "Asia/Ho_Chi_Minh",
            false,
            0,
            0,
            null,
            Instant.now(),
            Instant.now());
    when(commandService.updateStatus(eq(adminId), eq(targetId), any(), any())).thenReturn(detail);

    mockMvc
        .perform(
            patch("/api/admin/users/{id}/status", targetId)
                .with(
                    jwt()
                        .jwt(j -> j.subject(adminId.toString()).claim("role", "ADMIN").claim("email_verified", true))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"DISABLED\",\"reason\":\"Valid reason\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("DISABLED"));

    mockMvc
        .perform(
            post("/api/admin/users/{id}/verification-email", targetId)
                .with(
                    jwt()
                        .jwt(j -> j.subject(adminId.toString()).claim("role", "ADMIN").claim("email_verified", true))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
        .andExpect(status().isAccepted());

    mockMvc
        .perform(
            post("/api/admin/users/{id}/password-reset", targetId)
                .with(
                    jwt()
                        .jwt(j -> j.subject(adminId.toString()).claim("role", "ADMIN").claim("email_verified", true))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
        .andExpect(status().isAccepted());

    mockMvc
        .perform(
            delete("/api/admin/users/{id}/sessions/{familyId}", targetId, UUID.randomUUID())
                .with(
                    jwt()
                        .jwt(j -> j.subject(adminId.toString()).claim("role", "ADMIN").claim("email_verified", true))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(
            post("/api/admin/users/{id}/sessions/revoke-all", targetId)
                .with(
                    jwt()
                        .jwt(j -> j.subject(adminId.toString()).claim("role", "ADMIN").claim("email_verified", true))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
        .andExpect(status().isNoContent());

    when(auditService.list(any(), any(), any(), any(), any(), eq(0), eq(20)))
        .thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));
    mockMvc
        .perform(
            get("/api/admin/audit-logs")
                .with(
                    jwt()
                        .jwt(j -> j.subject(adminId.toString()).claim("role", "ADMIN").claim("email_verified", true))
                        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
        .andExpect(status().isOk());
  }

  @TestConfiguration
  static class TestBeans {
    @Bean
    ObjectMapper objectMapper() {
      return new ObjectMapper();
    }

    @Bean
    JwtProperties jwtProperties() {
      return new JwtProperties("test-secret-with-at-least-32-bytes-for-tests", 900000, 604800000, 3000);
    }

    @Bean
    GoogleProperties googleProperties() {
      return new GoogleProperties("test-google-client-id", "https://example.test/jwks");
    }
  }
}
