package com.healthcare.kallo.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.AuthProvider;
import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.model.profile.UserHealthProfile;
import com.healthcare.kallo.model.profile.enums.ActivityLevel;
import com.healthcare.kallo.model.profile.enums.Gender;
import com.healthcare.kallo.model.profile.enums.GoalType;
import com.healthcare.kallo.model.sys.DeviceToken;
import com.healthcare.kallo.model.sys.NotificationCampaign;
import com.healthcare.kallo.model.sys.NotificationSettings;
import com.healthcare.kallo.model.sys.enums.DevicePlatform;
import com.healthcare.kallo.model.sys.enums.NotificationCampaignStatus;
import com.healthcare.kallo.repository.admin.AdminAuditLogRepository;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.profile.UserHealthProfileRepository;
import com.healthcare.kallo.repository.sys.DeviceTokenRepository;
import com.healthcare.kallo.repository.sys.NotificationCampaignRepository;
import com.healthcare.kallo.repository.sys.NotificationRepository;
import com.healthcare.kallo.repository.sys.NotificationSettingsRepository;
import com.healthcare.kallo.repository.sys.NotificationTemplateRepository;
import com.healthcare.kallo.service.auth.EmailService;
import com.healthcare.kallo.service.auth.GoogleTokenVerifier;
import com.healthcare.kallo.service.auth.StorageService;
import com.healthcare.kallo.service.auth.TokenService;
import com.healthcare.kallo.service.sys.NotificationCampaignScheduler;
import com.healthcare.kallo.service.sys.PushMessage;
import com.healthcare.kallo.service.sys.PushSender;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Testcontainers
@SpringBootTest(
    properties = {
      "app.notification.admin.broadcast-enabled=true",
      "app.notification.admin.large-audience-confirmation-threshold=3",
      "app.notification.admin.batch-size=2"
    })
@ActiveProfiles("test")
@AutoConfigureMockMvc
class AdminNotificationsIntegrationTest {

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
  @Autowired UserHealthProfileRepository healthProfiles;
  @Autowired DeviceTokenRepository deviceTokens;
  @Autowired NotificationSettingsRepository notificationSettings;
  @Autowired NotificationRepository notifications;
  @Autowired NotificationTemplateRepository templates;
  @Autowired NotificationCampaignRepository campaigns;
  @Autowired AdminAuditLogRepository auditLogs;
  @Autowired NotificationCampaignScheduler scheduler;
  @Autowired TokenService tokenService;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired JdbcTemplate jdbc;

  @MockitoBean GoogleTokenVerifier googleTokenVerifier;
  @MockitoBean EmailService emailService;
  @MockitoBean StorageService storageService;
  @MockitoSpyBean PushSender pushSender;

  @Test
  void migrationV7AndAuthorizationAreEnforced() throws Exception {
    Integer idxDevPlat =
        jdbc.queryForObject(
            "SELECT count(*) FROM pg_indexes WHERE indexname = 'idx_device_tokens_platform_version'",
            Integer.class);
    Integer idxCampDue =
        jdbc.queryForObject(
            "SELECT count(*) FROM pg_indexes WHERE indexname = 'idx_notification_campaigns_due'",
            Integer.class);
    Integer idxNotifDedupe =
        jdbc.queryForObject(
            "SELECT count(*) FROM pg_indexes WHERE indexname = 'idx_notifications_campaign_dedupe'",
            Integer.class);
    assertThat(idxDevPlat).isEqualTo(1);
    assertThat(idxCampDue).isEqualTo(1);
    assertThat(idxNotifDedupe).isEqualTo(1);

    User user = createUser("nt-auth-u-" + System.nanoTime() + "@example.com", Role.USER, UserStatus.ACTIVE, true, "U");
    User disabledAdmin = createUser("nt-auth-dis-" + System.nanoTime() + "@example.com", Role.ADMIN, UserStatus.ACTIVE, true, "DA");
    String userToken = tokenService.issue(user).accessToken();
    String disabledToken = tokenService.issue(disabledAdmin).accessToken();
    disabledAdmin.setStatus(UserStatus.DISABLED);
    users.saveAndFlush(disabledAdmin);

    for (String path :
        List.of(
            "/api/admin/notifications/audience-options",
            "/api/admin/notifications/templates",
            "/api/admin/notifications/campaigns")) {
      mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
      mockMvc
          .perform(get(path).header("Authorization", "Bearer " + userToken))
          .andExpect(status().isForbidden());
      mockMvc
          .perform(get(path).header("Authorization", "Bearer " + disabledToken))
          .andExpect(status().isUnauthorized());
    }
  }

  @Test
  void templateCrudVersionConflictAndStatusChangesWork() throws Exception {
    User admin = createUser("nt-adm-tpl-" + System.nanoTime() + "@example.com", Role.ADMIN, UserStatus.ACTIVE, true, "Admin");
    String adminToken = tokenService.issue(admin).accessToken();
    String code = "SYS_UPDATE_" + Math.abs(System.nanoTime() % 10000);

    MvcResult createdRes =
        mockMvc
            .perform(
                post("/api/admin/notifications/templates")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {
                          "code": "%s",
                          "name": "Cập nhật tính năng",
                          "description": "Thông báo phát hành phiên bản mới",
                          "titleVi": "Xin chào {{displayName}}",
                          "bodyVi": "Phiên bản {{appVer}} đã sẵn sàng.",
                          "titleEn": "Hello {{displayName}}",
                          "bodyEn": "Version {{appVer}} is ready.",
                          "deepLink": "/updates",
                          "active": true
                        }
                        """.formatted(code)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.code").value(code))
            .andExpect(jsonPath("$.data.version").value(0))
            .andReturn();
    JsonNode tpl = objectMapper.readTree(createdRes.getResponse().getContentAsString()).get("data");
    UUID tplId = UUID.fromString(tpl.get("id").asText());

    // Duplicate code -> 409
    mockMvc
        .perform(
            post("/api/admin/notifications/templates")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "code": "%s",
                      "name": "Duplicate",
                      "titleVi": "A",
                      "bodyVi": "B",
                      "active": true
                    }
                    """.formatted(code)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("NOTIFICATION_TEMPLATE_CODE_EXISTS"));

    // Health placeholder rejected -> 400
    mockMvc
        .perform(
            post("/api/admin/notifications/templates")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "code": "BAD_HEALTH_TPL",
                      "name": "Bad",
                      "titleVi": "Hi",
                      "bodyVi": "Your weight is {{weight}}",
                      "active": true
                    }
                    """))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

    // No-op PUT keeps version and skips audit
    mockMvc
        .perform(
            put("/api/admin/notifications/templates/" + tplId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": 0,
                      "code": "SHOULD_BE_IGNORED",
                      "name": "Cập nhật tính năng",
                      "description": "Thông báo phát hành phiên bản mới",
                      "titleVi": "Xin chào {{displayName}}",
                      "bodyVi": "Phiên bản {{appVer}} đã sẵn sàng.",
                      "titleEn": "Hello {{displayName}}",
                      "bodyEn": "Version {{appVer}} is ready.",
                      "deepLink": "/updates",
                      "active": true
                    }
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.code").value(code))
        .andExpect(jsonPath("$.data.version").value(0));

    // Stale version -> 409 VERSION_CONFLICT
    mockMvc
        .perform(
            put("/api/admin/notifications/templates/" + tplId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": 99,
                      "name": "Cập nhật",
                      "titleVi": "Xin chào",
                      "bodyVi": "Nội dung",
                      "active": true,
                      "reason": "Update copy"
                    }
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("VERSION_CONFLICT"));

    // Deactivate & filter
    mockMvc
        .perform(
            post("/api/admin/notifications/templates/" + tplId + "/deactivate")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    { "version": 0, "reason": "Ngừng dùng mẫu cũ" }
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.active").value(false))
        .andExpect(jsonPath("$.data.version").value(1));

    mockMvc
        .perform(
            get("/api/admin/notifications/templates")
                .param("q", code)
                .param("active", "false")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(1));

    mockMvc
        .perform(
            get("/api/admin/audit-logs")
                .param("targetKey", code)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(2));
  }

  @Test
  void audienceTargetingBroadcastDeliveryAndSchedulingLifecycleWork() throws Exception {
    User admin = createUser("nt-adm-camp-" + System.nanoTime() + "@example.com", Role.ADMIN, UserStatus.ACTIVE, true, "Admin");
    User targetEn = createUser("nt-en-" + System.nanoTime() + "@example.com", Role.USER, UserStatus.ACTIVE, true, "Minh");
    User targetViNoPush = createUser("nt-vi-" + System.nanoTime() + "@example.com", Role.USER, UserStatus.ACTIVE, true, "Lan");
    User otherGoal = createUser("nt-other-" + System.nanoTime() + "@example.com", Role.USER, UserStatus.ACTIVE, true, "Nam");
    User disabledUser = createUser("nt-dis-" + System.nanoTime() + "@example.com", Role.USER, UserStatus.DISABLED, true, "Dis");

    String adminToken = tokenService.issue(admin).accessToken();
    String targetEnToken = tokenService.issue(targetEn).accessToken();
    String targetViToken = tokenService.issue(targetViNoPush).accessToken();

    // Profiles
    createProfile(targetEn.getId(), GoalType.LOSE_WEIGHT);
    createProfile(targetViNoPush.getId(), GoalType.LOSE_WEIGHT);
    createProfile(otherGoal.getId(), GoalType.GAIN_WEIGHT);

    // Notification settings
    saveSettings(targetEn.getId(), "en", true);
    saveSettings(targetViNoPush.getId(), "vi", false);

    // Devices: targetEn has BOTH IOS 1.0.0 AND ANDROID 2.0.0; targetViNoPush has IOS 1.0.0; otherGoal has IOS 1.0.0
    String iosTargetToken = "fcm-ios-100-" + UUID.randomUUID();
    String androidWrongToken = "fcm-and-200-" + UUID.randomUUID();
    String noPushIosToken = "fcm-ios-nopush-" + UUID.randomUUID();
    saveDevice(targetEn.getId(), iosTargetToken, DevicePlatform.IOS, "1.0.0");
    saveDevice(targetEn.getId(), androidWrongToken, DevicePlatform.ANDROID, "2.0.0");
    saveDevice(targetViNoPush.getId(), noPushIosToken, DevicePlatform.IOS, "1.0.0");
    saveDevice(otherGoal.getId(), "fcm-other-" + UUID.randomUUID(), DevicePlatform.IOS, "1.0.0");
    saveDevice(disabledUser.getId(), "fcm-dis-" + UUID.randomUUID(), DevicePlatform.IOS, "1.0.0");

    // Audience options & estimate
    mockMvc
        .perform(
            get("/api/admin/notifications/audience-options")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.broadcastEnabled").value(true))
        .andExpect(jsonPath("$.data.appVersions").value(org.hamcrest.Matchers.hasItems("1.0.0", "2.0.0")));

    // Segment IOS + 1.0.0 + LOSE_WEIGHT -> should match ONLY 2 users (targetEn & targetViNoPush) and 2 IOS tokens!
    mockMvc
        .perform(
            post("/api/admin/notifications/campaigns/estimate")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "platforms": ["IOS"],
                      "appVersions": ["1.0.0"],
                      "goals": ["LOSE_WEIGHT"]
                    }
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.estimatedUsers").value(2))
        .andExpect(jsonPath("$.data.estimatedPushDevices").value(2))
        .andExpect(jsonPath("$.data.byPlatform.IOS").value(2))
        .andExpect(jsonPath("$.data.byPlatform.ANDROID").value(0))
        .andExpect(jsonPath("$.data.byGoal.LOSE_WEIGHT").value(2));

    // ALL estimate >= 3 triggers confirmation requirement on SEND_NOW -> 422
    UUID confirmReqId = UUID.randomUUID();
    mockMvc
        .perform(
            post("/api/admin/notifications/campaigns")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "clientRequestId": "%s",
                      "name": "All Users Needs Confirm",
                      "mode": "SEND_NOW",
                      "titleVi": "Chung",
                      "bodyVi": "Nội dung chung",
                      "confirmLargeAudience": false,
                      "reason": "Test large audience confirmation gate"
                    }
                    """.formatted(confirmReqId)))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.error.code").value("CAMPAIGN_NEEDS_CONFIRMATION"));

    // Create template first
    MvcResult tplRes =
        mockMvc
            .perform(
                post("/api/admin/notifications/templates")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {
                          "code": "IOS_HOTFIX_%d",
                          "name": "iOS 1.0.0 Hotfix",
                          "titleVi": "Chào {{displayName}}, cập nhật {{ver}}",
                          "bodyVi": "Vui lòng cập nhật ứng dụng iOS lên {{ver}}.",
                          "titleEn": "Hi {{displayName}}, update to {{ver}}",
                          "bodyEn": "Please update your iOS app to {{ver}}.",
                          "pushTitleEn": "iOS update available",
                          "pushBodyEn": "Tap to update your iOS app.",
                          "deepLink": "/update-app",
                          "active": true
                        }
                        """.formatted(Math.abs(System.nanoTime() % 100000))))
            .andExpect(status().isCreated())
            .andReturn();
    UUID templateId =
        UUID.fromString(
            objectMapper.readTree(tplRes.getResponse().getContentAsString()).get("data").get("id").asText());

    // Send targeted SEND_NOW campaign + test idempotency replay & reuse!
    UUID campReqId = UUID.randomUUID();
    String sendBody = """
        {
          "clientRequestId": "%s",
          "name": "iOS 1.0.0 Lose Weight Update",
          "mode": "SEND_NOW",
          "templateId": "%s",
          "variables": { "ver": "1.1.0" },
          "audience": {
            "platforms": ["IOS"],
            "appVersions": ["1.0.0"],
            "goals": ["LOSE_WEIGHT"]
          },
          "reason": "Thông báo bản vá lỗi iOS 1.0.0"
        }
        """.formatted(campReqId, templateId);

    MvcResult campRes =
        mockMvc
            .perform(
                post("/api/admin/notifications/campaigns")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(APPLICATION_JSON)
                    .content(sendBody))
            .andExpect(status().isCreated())
            .andReturn();
    UUID campaignId =
        UUID.fromString(
            objectMapper.readTree(campRes.getResponse().getContentAsString()).get("data").get("id").asText());

    // Idempotent replay -> 200 replayed=true
    mockMvc
        .perform(
            post("/api/admin/notifications/campaigns")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content(sendBody))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.replayed").value(true));

    // Reused key with different name -> 409 IDEMPOTENCY_KEY_REUSED
    mockMvc
        .perform(
            post("/api/admin/notifications/campaigns")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content(sendBody.replace("iOS 1.0.0 Lose Weight Update", "Changed Name")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REUSED"));

    // Wait for async batch dispatcher to complete (usually < 500ms)
    NotificationCampaign completed = awaitCampaignDone(campaignId);
    assertThat(completed.getStatus()).isEqualTo(NotificationCampaignStatus.COMPLETED);
    assertThat(completed.getTargetedUsers()).isEqualTo(2);
    assertThat(completed.getDeliveredInApp()).isEqualTo(2);
    assertThat(completed.getPushDispatched()).isEqualTo(1);
    assertThat(completed.getSuppressedCount()).isEqualTo(1);
    assertThat(completed.getDuplicateCount()).isZero();

    // Wait for async push task executor to flush markPushed before asserting pushSender & livePushedCount
    awaitPushedCount(campaignId, 1L);

    // Verify PushSender received ONLY iosTargetToken (NOT androidWrongToken or noPushIosToken!)
    ArgumentCaptor<List<String>> tokenCaptor = ArgumentCaptor.forClass(List.class);
    verify(pushSender, atLeastOnce()).send(any(PushMessage.class), tokenCaptor.capture());
    assertThat(tokenCaptor.getAllValues())
        .anySatisfy(tokens -> assertThat(tokens).containsExactly(iosTargetToken));
    assertThat(tokenCaptor.getAllValues())
        .noneSatisfy(tokens -> assertThat(tokens).containsAnyOf(androidWrongToken, noPushIosToken));

    // targetEn sees localized EN notification; mark read -> verify liveReadCount updates in GET detail!
    MvcResult enNotifs =
        mockMvc
            .perform(get("/api/notifications").header("Authorization", "Bearer " + targetEnToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items.length()").value(1))
            .andExpect(jsonPath("$.data.items[0].title").value("Hi Minh, update to 1.1.0"))
            .andExpect(jsonPath("$.data.items[0].data.deepLink").value("/update-app"))
            .andReturn();
    UUID notifId =
        UUID.fromString(
            objectMapper.readTree(enNotifs.getResponse().getContentAsString())
                .get("data").get("items").get(0).get("id").asText());

    mockMvc
        .perform(put("/api/notifications/" + notifId + "/read").header("Authorization", "Bearer " + targetEnToken))
        .andExpect(status().isNoContent());

    // targetViNoPush still got VI notification in-app even though pushEnabled=false!
    mockMvc
        .perform(get("/api/notifications").header("Authorization", "Bearer " + targetViToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items[0].title").value("Chào Lan, cập nhật 1.1.0"));

    // Untargeted otherGoal received 0 notifications
    assertThat(notifications.countByUserIdAndReadFalseAndDeletedAtIsNull(otherGoal.getId())).isZero();

    // Live metrics on campaign detail
    mockMvc
        .perform(
            get("/api/admin/notifications/campaigns/" + campaignId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.liveReadCount").value(1))
        .andExpect(jsonPath("$.data.livePushedCount").value(1));

    // Scheduling lifecycle: DRAFT -> past schedule rejected -> valid schedule -> reschedule -> cancel -> due scheduled execution
    MvcResult draftRes =
        mockMvc
            .perform(
                post("/api/admin/notifications/campaigns")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {
                          "clientRequestId": "%s",
                          "name": "Scheduled Reminder",
                          "mode": "DRAFT",
                          "audience": { "goals": ["GAIN_WEIGHT"] },
                          "titleVi": "Mục tiêu tăng cân",
                          "bodyVi": "Hãy giữ vững thực đơn hôm nay!"
                        }
                        """.formatted(UUID.randomUUID())))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.status").value("DRAFT"))
            .andReturn();
    UUID schedId =
        UUID.fromString(
            objectMapper.readTree(draftRes.getResponse().getContentAsString()).get("data").get("id").asText());

    // Past schedule -> 400 INVALID_SCHEDULE_TIME
    mockMvc
        .perform(
            post("/api/admin/notifications/campaigns/" + schedId + "/schedule")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": 0,
                      "scheduledAt": "%s",
                      "reason": "Try past time"
                    }
                    """.formatted(Instant.now().minusSeconds(60))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_SCHEDULE_TIME"));

    // Schedule in future
    mockMvc
        .perform(
            post("/api/admin/notifications/campaigns/" + schedId + "/schedule")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": 0,
                      "scheduledAt": "%s",
                      "reason": "Schedule for tomorrow morning"
                    }
                    """.formatted(Instant.now().plusSeconds(3600))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.data.version").value(1));

    // Simulate due time reached and run scheduler
    jdbc.update(
        "UPDATE notification_campaigns SET scheduled_at = ? WHERE id = ?",
        java.sql.Timestamp.from(Instant.now().minusSeconds(5)),
        schedId);
    assertThat(scheduler.processDueCampaigns()).isEqualTo(1);
    assertThat(scheduler.processDueCampaigns()).isZero();

    mockMvc
        .perform(
            get("/api/admin/notifications/campaigns/" + schedId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("COMPLETED"))
        .andExpect(jsonPath("$.data.targetedUsers").value(1))
        .andExpect(jsonPath("$.data.deliveredInApp").value(1));
    assertThat(notifications.countByUserIdAndReadFalseAndDeletedAtIsNull(otherGoal.getId())).isEqualTo(1);

    // Create & cancel draft
    MvcResult toCancelRes =
        mockMvc
            .perform(
                post("/api/admin/notifications/campaigns")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {
                          "clientRequestId": "%s",
                          "name": "Cancelable Campaign",
                          "mode": "SCHEDULE",
                          "titleVi": "Hủy",
                          "bodyVi": "Sẽ bị hủy",
                          "scheduledAt": "%s",
                          "reason": "Schedule then cancel"
                        }
                        """.formatted(UUID.randomUUID(), Instant.now().plusSeconds(3600))))
            .andExpect(status().isCreated())
            .andReturn();
    UUID cancelId =
        UUID.fromString(
            objectMapper.readTree(toCancelRes.getResponse().getContentAsString()).get("data").get("id").asText());

    mockMvc
        .perform(
            post("/api/admin/notifications/campaigns/" + cancelId + "/cancel")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    { "version": 0, "reason": "Không cần gửi nữa" }
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("CANCELLED"));

    // List campaign history with status filter
    mockMvc
        .perform(
            get("/api/admin/notifications/campaigns")
                .param("status", "COMPLETED")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(2));
  }

  private NotificationCampaign awaitCampaignDone(UUID campaignId) throws InterruptedException {
    long deadline = System.currentTimeMillis() + 5000L;
    while (System.currentTimeMillis() < deadline) {
      NotificationCampaign c = campaigns.findById(campaignId).orElseThrow();
      if (c.getStatus() != NotificationCampaignStatus.PROCESSING) {
        return c;
      }
      Thread.sleep(50);
    }
    return campaigns.findById(campaignId).orElseThrow();
  }

  private void awaitPushedCount(UUID campaignId, long expectedPushed) throws InterruptedException {
    long deadline = System.currentTimeMillis() + 5000L;
    while (System.currentTimeMillis() < deadline) {
      List<Object[]> rows = notifications.summarizeCampaignDelivery("campaign:" + campaignId);
      long pushed = rows.isEmpty() || rows.get(0)[1] == null ? 0L : ((Number) rows.get(0)[1]).longValue();
      if (pushed >= expectedPushed) {
        return;
      }
      Thread.sleep(50);
    }
  }

  private User createUser(
      String email, Role role, UserStatus status, boolean verified, String displayName) {
    User u = new User();
    u.setEmail(email);
    u.setPasswordHash(passwordEncoder.encode("Password1"));
    u.setDisplayName(displayName);
    u.setAuthProvider(AuthProvider.LOCAL);
    u.setRole(role);
    u.setEmailVerified(verified);
    u.setStatus(status);
    u.setTimezone("Asia/Ho_Chi_Minh");
    return users.saveAndFlush(u);
  }

  private void createProfile(UUID userId, GoalType goal) {
    UserHealthProfile p = new UserHealthProfile();
    p.setUserId(userId);
    p.setGender(Gender.MALE);
    p.setDob(LocalDate.of(1995, 1, 1));
    p.setHeightCm(new BigDecimal("170.00"));
    p.setWeightKg(new BigDecimal("65.00"));
    p.setActivityLevel(ActivityLevel.MODERATELY_ACTIVE);
    p.setGoalType(goal);
    p.setTargetWeightKg(goal == GoalType.MAINTAIN_WEIGHT ? null : new BigDecimal(goal == GoalType.LOSE_WEIGHT ? "60.00" : "70.00"));
    p.setWeeklyRateKg(goal == GoalType.MAINTAIN_WEIGHT ? BigDecimal.ZERO.setScale(2) : new BigDecimal("0.50"));
    p.setBmr(new BigDecimal("1600.00"));
    p.setTdee(new BigDecimal("2200.00"));
    p.setDailyCalorieGoal(new BigDecimal("2000.00"));
    p.setCarbGrams(new BigDecimal("250.00"));
    p.setProteinGrams(new BigDecimal("120.00"));
    p.setFatGrams(new BigDecimal("60.00"));
    p.setWaterLiters(new BigDecimal("2.00"));
    healthProfiles.saveAndFlush(p);
  }

  private void saveSettings(UUID userId, String lang, boolean pushEnabled) {
    NotificationSettings s = new NotificationSettings();
    s.setUserId(userId);
    s.setLanguage(lang);
    s.setPushEnabled(pushEnabled);
    notificationSettings.saveAndFlush(s);
  }

  private void saveDevice(UUID userId, String token, DevicePlatform platform, String appVersion) {
    DeviceToken dt = new DeviceToken();
    dt.setUserId(userId);
    dt.setToken(token);
    dt.setPlatform(platform);
    dt.setLocale("vi");
    dt.setAppVersion(appVersion);
    deviceTokens.saveAndFlush(dt);
  }
}
