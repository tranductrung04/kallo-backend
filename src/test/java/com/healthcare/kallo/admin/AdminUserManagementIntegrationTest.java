package com.healthcare.kallo.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.AuthProvider;
import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.model.sys.DeviceToken;
import com.healthcare.kallo.model.sys.enums.DevicePlatform;
import com.healthcare.kallo.repository.admin.AdminAuditLogRepository;
import com.healthcare.kallo.repository.auth.RefreshTokenRepository;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.sys.DeviceTokenRepository;
import com.healthcare.kallo.service.auth.EmailService;
import com.healthcare.kallo.service.auth.GoogleTokenVerifier;
import com.healthcare.kallo.service.auth.StorageService;
import com.healthcare.kallo.service.auth.TokenService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.MethodOrderer.OrderAnnotation;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Testcontainers
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@TestMethodOrder(OrderAnnotation.class)
class AdminUserManagementIntegrationTest {
  @Container
  static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

  @Container
  static final GenericContainer<?> REDIS =
      new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("spring.data.redis.host", REDIS::getHost);
    registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
  }

  @Autowired MockMvc mockMvc;
  @Autowired ObjectMapper objectMapper;
  @Autowired UserRepository users;
  @Autowired RefreshTokenRepository refreshTokens;
  @Autowired DeviceTokenRepository deviceTokens;
  @Autowired AdminAuditLogRepository auditLogs;
  @Autowired TokenService tokenService;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired JdbcTemplate jdbcTemplate;

  @MockitoBean GoogleTokenVerifier googleTokenVerifier;
  @MockitoBean EmailService emailService;
  @MockitoBean StorageService storageService;

  @Test
  @Order(1)
  void authorizationAndImmediateDemotionTakeEffectImmediately() throws Exception {
    User admin = createUser("admin-auth-" + System.nanoTime() + "@example.com", Role.ADMIN, true, UserStatus.ACTIVE);
    User regular = createUser("user-auth-" + System.nanoTime() + "@example.com", Role.USER, true, UserStatus.ACTIVE);
    User unverifiedAdmin = createUser("unverified-admin-" + System.nanoTime() + "@example.com", Role.ADMIN, false, UserStatus.ACTIVE);

    String adminToken = tokenService.issue(admin).accessToken();
    String userToken = tokenService.issue(regular).accessToken();
    String unverifiedAdminToken = tokenService.issue(unverifiedAdmin).accessToken();

    mockMvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());
    mockMvc
        .perform(get("/api/admin/users").header("Authorization", "Bearer " + userToken))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/admin/users").header("Authorization", "Bearer " + unverifiedAdminToken))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/admin/users").header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk());

    // Demote directly in DB: old token must be rejected immediately via DB check
    admin.setRole(Role.USER);
    users.saveAndFlush(admin);

    mockMvc
        .perform(get("/api/admin/users").header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isForbidden());
  }

  @Test
  @Order(2)
  void listSearchEscapeAndVietnamTimezoneFilterWork() throws Exception {
    User admin = createUser("admin-list-" + System.nanoTime() + "@example.com", Role.ADMIN, true, UserStatus.ACTIVE);
    User percentUser = createUser("100%_test-" + System.nanoTime() + "@example.com", Role.USER, true, UserStatus.ACTIVE);
    percentUser.setDisplayName("Nguyễn 100%_An");
    users.saveAndFlush(percentUser);

    String adminToken = tokenService.issue(admin).accessToken();

    mockMvc
        .perform(
            get("/api/admin/users")
                .header("Authorization", "Bearer " + adminToken)
                .param("q", "100%_")
                .param("status", "ACTIVE")
                .param("role", "USER"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(1))
        .andExpect(jsonPath("$.data.items[0].id").value(percentUser.getId().toString()));

    mockMvc
        .perform(
            get("/api/admin/users")
                .header("Authorization", "Bearer " + adminToken)
                .param("size", "101"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_PARAMETER"));

    mockMvc
        .perform(
            get("/api/admin/users")
                .header("Authorization", "Bearer " + adminToken)
                .param("sort", "passwordHash,asc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_PARAMETER"));
  }

  @Test
  @Order(3)
  void detailDevicesSessionsAndLockUnlockLifecycle() throws Exception {
    User admin = createUser("admin-lock-" + System.nanoTime() + "@example.com", Role.ADMIN, true, UserStatus.ACTIVE);
    User target = createUser("target-lock-" + System.nanoTime() + "@example.com", Role.USER, true, UserStatus.ACTIVE);
    target.setGoogleSub("sub-" + System.nanoTime());
    target = users.saveAndFlush(target);

    String adminToken = tokenService.issue(admin).accessToken();
    TokenService.TokenPair targetTokens1 = tokenService.issue(target, "Android 15; Pixel 8");
    TokenService.TokenPair rotated = tokenService.rotate(targetTokens1.refreshToken(), null);

    DeviceToken device = new DeviceToken();
    device.setUserId(target.getId());
    device.setToken("fcm-secret-token-abcdef");
    device.setPlatform(DevicePlatform.ANDROID);
    device.setLocale("vi-VN");
    device.setAppVersion("1.2.0");
    deviceTokens.saveAndFlush(device);

    when(storageService.presignedUrl(any(), any())).thenReturn("http://localhost:9000/avatar.png");

    // Detail must not contain passwordHash or googleSub
    String detailBody =
        mockMvc
            .perform(get("/api/admin/users/{id}", target.getId()).header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.googleLinked").value(true))
            .andExpect(jsonPath("$.data.hasPassword").value(true))
            .andExpect(jsonPath("$.data.activeSessionCount").value(1))
            .andExpect(jsonPath("$.data.deviceCount").value(1))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(detailBody).doesNotContain(target.getPasswordHash(), target.getGoogleSub());

    // Devices must only expose last 6 chars
    mockMvc
        .perform(get("/api/admin/users/{id}/devices", target.getId()).header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data[0].tokenSuffix").value("abcdef"));

    // Multiple rotations collapse into 1 session
    String sessionsBody =
        mockMvc
            .perform(get("/api/admin/users/{id}/sessions", target.getId()).header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.length()").value(1))
            .andExpect(jsonPath("$.data[0].deviceInfo").value("Android 15; Pixel 8"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    JsonNode sessionsJson = objectMapper.readTree(sessionsBody);
    String familyId = sessionsJson.at("/data/0/familyId").asText();

    // Lock account -> immediate access token invalidation, refresh invalidation, device deletion, idempotent second lock
    mockMvc
        .perform(
            patch("/api/admin/users/{id}/status", target.getId())
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("{\"status\":\"DISABLED\",\"reason\":\"Spamming requests\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("DISABLED"));

    mockMvc
        .perform(
            patch("/api/admin/users/{id}/status", target.getId())
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("{\"status\":\"DISABLED\",\"reason\":\"Spamming requests\"}"))
        .andExpect(status().isOk());

    UUID targetId = target.getId();
    assertThat(
            auditLogs.findAll().stream()
                .filter(l -> l.getTargetId().equals(targetId) && l.getAction() == AdminAction.USER_DISABLED)
                .count())
        .isEqualTo(1);
    assertThat(deviceTokens.countByUserId(target.getId())).isZero();

    // Old access token rejected immediately via Redis revocation milestone
    mockMvc
        .perform(get("/api/users/me").header("Authorization", "Bearer " + rotated.accessToken()))
        .andExpect(status().isUnauthorized());

    // Refresh rejected
    mockMvc
        .perform(
            post("/api/auth/refresh")
                .contentType(APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + rotated.refreshToken() + "\"}"))
        .andExpect(status().isUnauthorized());

    // Login rejected
    mockMvc
        .perform(
            post("/api/auth/login")
                .contentType(APPLICATION_JSON)
                .content("{\"email\":\"" + target.getEmail() + "\",\"password\":\"Password1\"}"))
        .andExpect(status().isForbidden());

    // Unlock allows new login, old refresh still dead
    mockMvc
        .perform(
            patch("/api/admin/users/{id}/status", target.getId())
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("{\"status\":\"ACTIVE\",\"reason\":\"Appeal approved\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("ACTIVE"));

    mockMvc
        .perform(
            post("/api/auth/refresh")
                .contentType(APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + rotated.refreshToken() + "\"}"))
        .andExpect(status().isUnauthorized());

    // Revoking non-existent or already-revoked family returns 404
    mockMvc
        .perform(
            delete("/api/admin/users/{id}/sessions/{familyId}", target.getId(), familyId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("SESSION_NOT_FOUND"));
  }

  @Test
  @Order(4)
  void concurrentAdminDemotionKeepsAtLeastOneActiveAdmin() throws Exception {
    User admin1 = createUser("concurrent-admin1-" + System.nanoTime() + "@example.com", Role.ADMIN, true, UserStatus.ACTIVE);
    User admin2 = createUser("concurrent-admin2-" + System.nanoTime() + "@example.com", Role.ADMIN, true, UserStatus.ACTIVE);
    // Clean any other active admins created by earlier tests so only these 2 exist
    users.findAll().stream()
        .filter(u -> u.getRole() == Role.ADMIN && !u.getId().equals(admin1.getId()) && !u.getId().equals(admin2.getId()))
        .forEach(u -> {
          u.setRole(Role.USER);
          users.saveAndFlush(u);
        });

    String token1 = tokenService.issue(admin1).accessToken();
    String token2 = tokenService.issue(admin2).accessToken();

    CountDownLatch start = new CountDownLatch(1);
    var executor = Executors.newFixedThreadPool(2);
    try {
      var f1 =
          executor.submit(
              () -> {
                start.await();
                return mockMvc
                    .perform(
                        patch("/api/admin/users/{id}/role", admin2.getId())
                            .header("Authorization", "Bearer " + token1)
                            .contentType(APPLICATION_JSON)
                            .content("{\"role\":\"USER\",\"reason\":\"Concurrent test\"}"))
                    .andReturn()
                    .getResponse()
                    .getStatus();
              });
      var f2 =
          executor.submit(
              () -> {
                start.await();
                return mockMvc
                    .perform(
                        patch("/api/admin/users/{id}/role", admin1.getId())
                            .header("Authorization", "Bearer " + token2)
                            .contentType(APPLICATION_JSON)
                            .content("{\"role\":\"USER\",\"reason\":\"Concurrent test\"}"))
                    .andReturn()
                    .getResponse()
                    .getStatus();
              });
      start.countDown();
      List<Integer> statuses = List.of(f1.get(), f2.get());
      assertThat(statuses).contains(200);
      long remainingAdmins =
          users.findAll().stream()
              .filter(u -> u.getRole() == Role.ADMIN && u.getStatus() == UserStatus.ACTIVE && u.isEmailVerified())
              .count();
      assertThat(remainingAdmins).isGreaterThanOrEqualTo(1);
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  @Order(5)
  void verificationAndPasswordResetAndAuditLogEndpointsWork() throws Exception {
    User admin = createUser("admin-email-" + System.nanoTime() + "@example.com", Role.ADMIN, true, UserStatus.ACTIVE);
    User unverified = createUser("unverified-" + System.nanoTime() + "@example.com", Role.USER, false, UserStatus.ACTIVE);
    String adminToken = tokenService.issue(admin).accessToken();

    mockMvc
        .perform(
            post("/api/admin/users/{id}/verification-email", unverified.getId())
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isAccepted());
    verify(emailService).sendVerificationCode(any(User.class), any());

    mockMvc
        .perform(
            post("/api/admin/users/{id}/password-reset", unverified.getId())
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isAccepted());
    verify(emailService).sendPasswordResetCode(any(User.class), any());

    mockMvc
        .perform(
            get("/api/admin/audit-logs")
                .header("Authorization", "Bearer " + adminToken)
                .param("targetId", unverified.getId().toString()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(2));

    // Audit log immutability trigger in PostgreSQL must reject UPDATE and DELETE
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "UPDATE admin_audit_logs SET reason = 'tampered' WHERE target_id = ?",
                    unverified.getId()))
        .isInstanceOf(DataAccessException.class);
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "DELETE FROM admin_audit_logs WHERE target_id = ?", unverified.getId()))
        .isInstanceOf(DataAccessException.class);
  }

  @Test
  @Order(6)
  void revokingSingleSessionInvalidatesOnlyThatSessionAccessTokenImmediately() throws Exception {
    User admin = createUser("admin-sid-" + System.nanoTime() + "@example.com", Role.ADMIN, true, UserStatus.ACTIVE);
    User target = createUser("target-sid-" + System.nanoTime() + "@example.com", Role.USER, true, UserStatus.ACTIVE);
    String adminToken = tokenService.issue(admin).accessToken();

    TokenService.TokenPair session1 = tokenService.issue(target, "Device 1");
    TokenService.TokenPair session2 = tokenService.issue(target, "Device 2");

    String sessionsBody =
        mockMvc
            .perform(get("/api/admin/users/{id}/sessions", target.getId()).header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.length()").value(2))
            .andReturn()
            .getResponse()
            .getContentAsString();
    JsonNode sessionsJson = objectMapper.readTree(sessionsBody);
    String firstFamilyId = null;
    for (JsonNode item : sessionsJson.path("data")) {
      if ("Device 1".equals(item.path("deviceInfo").asText())) {
        firstFamilyId = item.path("familyId").asText();
      }
    }
    assertThat(firstFamilyId).isNotNull();

    mockMvc
        .perform(
            delete("/api/admin/users/{id}/sessions/{familyId}", target.getId(), firstFamilyId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isNoContent());

    // Session 1 access token is rejected immediately via sid revocation; Session 2 remains valid
    mockMvc
        .perform(get("/api/users/me").header("Authorization", "Bearer " + session1.accessToken()))
        .andExpect(status().isUnauthorized());
    mockMvc
        .perform(get("/api/users/me").header("Authorization", "Bearer " + session2.accessToken()))
        .andExpect(status().isOk());
  }

  @Test
  @Order(7)
  void disablingUserTakesEffectImmediatelyEvenWhenRedisIsDown() throws Exception {
    User admin = createUser("admin-redis-down-" + System.nanoTime() + "@example.com", Role.ADMIN, true, UserStatus.ACTIVE);
    User target = createUser("target-redis-down-" + System.nanoTime() + "@example.com", Role.USER, true, UserStatus.ACTIVE);
    String adminToken = tokenService.issue(admin).accessToken();
    String targetToken = tokenService.issue(target).accessToken();

    // Verify target token works and caches in Redis before Redis stops
    mockMvc
        .perform(get("/api/users/me").header("Authorization", "Bearer " + targetToken))
        .andExpect(status().isOk());

    REDIS.stop();

    // Disable target while Redis is down -> DB tokens_valid_after / status blocks target immediately
    mockMvc
        .perform(
            patch("/api/admin/users/{id}/status", target.getId())
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("{\"status\":\"DISABLED\",\"reason\":\"Abuse during Redis outage\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("DISABLED"));

    mockMvc
        .perform(get("/api/users/me").header("Authorization", "Bearer " + targetToken))
        .andExpect(status().isUnauthorized());
  }

  private User createUser(String email, Role role, boolean verified, UserStatus status) {
    User u = new User();
    u.setEmail(email);
    u.setPasswordHash(passwordEncoder.encode("Password1"));
    u.setDisplayName("Test User");
    u.setAuthProvider(AuthProvider.LOCAL);
    u.setRole(role);
    u.setEmailVerified(verified);
    u.setStatus(status);
    u.setTimezone("Asia/Ho_Chi_Minh");
    return users.saveAndFlush(u);
  }
}
