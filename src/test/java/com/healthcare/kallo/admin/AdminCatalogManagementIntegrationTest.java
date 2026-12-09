package com.healthcare.kallo.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.healthcare.kallo.dto.response.plan.MealPlanDayResponse;
import com.healthcare.kallo.dto.response.plan.MealPlanItemResponse;
import com.healthcare.kallo.dto.response.plan.MealPlanResponse;
import com.healthcare.kallo.dto.response.plan.MealPlanSlotResponse;
import com.healthcare.kallo.model.act.ActivityLog;
import com.healthcare.kallo.model.act.ActivityType;
import com.healthcare.kallo.model.act.BodyMetric;
import com.healthcare.kallo.model.act.WeightLog;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.AuthProvider;
import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.model.food.Food;
import com.healthcare.kallo.model.profile.ChronicCondition;
import com.healthcare.kallo.model.profile.UserHealthProfile;
import com.healthcare.kallo.model.profile.enums.ActivityLevel;
import com.healthcare.kallo.model.profile.enums.Gender;
import com.healthcare.kallo.model.profile.enums.GoalType;
import com.healthcare.kallo.repository.act.ActivityLogRepository;
import com.healthcare.kallo.repository.act.ActivityTypeRepository;
import com.healthcare.kallo.repository.act.WeightLogRepository;
import com.healthcare.kallo.repository.admin.AdminAuditLogRepository;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.food.FoodRepository;
import com.healthcare.kallo.repository.profile.ChronicConditionRepository;
import com.healthcare.kallo.repository.profile.UserHealthProfileRepository;
import com.healthcare.kallo.service.act.ActivityCodeAliases;
import com.healthcare.kallo.service.auth.EmailService;
import com.healthcare.kallo.service.auth.GoogleTokenVerifier;
import com.healthcare.kallo.service.auth.StorageService;
import com.healthcare.kallo.service.auth.TokenService;
import com.healthcare.kallo.service.chat.ChatContextData;
import com.healthcare.kallo.service.chat.HealthChatContextProvider;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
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
class AdminCatalogManagementIntegrationTest {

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
  @Autowired ActivityTypeRepository activityTypes;
  @Autowired ActivityLogRepository activityLogs;
  @Autowired WeightLogRepository weightLogs;
  @Autowired ChronicConditionRepository chronicConditions;
  @Autowired UserHealthProfileRepository healthProfiles;
  @Autowired FoodRepository foods;
  @Autowired AdminAuditLogRepository auditLogs;
  @Autowired HealthChatContextProvider chatContextProvider;
  @Autowired TokenService tokenService;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired JdbcTemplate jdbcTemplate;

  @MockitoBean GoogleTokenVerifier googleTokenVerifier;
  @MockitoBean EmailService emailService;
  @MockitoBean StorageService storageService;

  @BeforeEach
  void stubStorage() {
    doNothing().when(storageService).upload(anyString(), any(), any(Long.class), anyString());
    doNothing().when(storageService).delete(anyString());
    when(storageService.presignedUrl(anyString(), any(Duration.class)))
        .thenAnswer(inv -> "http://localhost:9000/kallo-bucket/" + inv.getArgument(0) + "?sig=1");
  }

  @Test
  void migrationV5ConstraintsAliasesAndAuthorizationAreEnforced() throws Exception {
    // 1. Seed data + V5 rename & constraints verified
    assertThat(activityTypes.findById("LACROSSE").orElseThrow().getNameVi())
        .isEqualTo("Bóng vợt Lacrosse");
    assertThat(activityTypes.findById("RACQUETBALL").orElseThrow().getNameVi())
        .isEqualTo("Bóng vợt Racquetball");

    // Every alias target exists in DB and is in coreCodes()
    for (String target : ActivityCodeAliases.allAliases().values()) {
      assertThat(activityTypes.findById(target)).isPresent();
      assertThat(ActivityCodeAliases.isCoreCode(target)).isTrue();
    }

    // Indexes & constraints exist in PostgreSQL
    Integer uqActName =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM pg_indexes WHERE indexname = 'uq_activity_types_name_vi'",
            Integer.class);
    Integer uqCondName =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM pg_indexes WHERE indexname = 'uq_chronic_conditions_name'",
            Integer.class);
    Integer idxTargetKey =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM pg_indexes WHERE indexname = 'idx_admin_audit_target_key'",
            Integer.class);
    Integer idxActLogType =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM pg_indexes WHERE indexname = 'idx_activity_logs_type'",
            Integer.class);
    assertThat(uqActName).isEqualTo(1);
    assertThat(uqCondName).isEqualTo(1);
    assertThat(idxTargetKey).isEqualTo(1);
    assertThat(idxActLogType).isEqualTo(1);

    // 2. Authorization: unauthenticated -> 401; regular USER -> 403; disabled ADMIN -> 401
    User user = createUser("cat-user-" + System.nanoTime() + "@example.com", Role.USER, UserStatus.ACTIVE);
    User disabledAdmin =
        createUser("cat-dis-admin-" + System.nanoTime() + "@example.com", Role.ADMIN, UserStatus.ACTIVE);
    String userToken = tokenService.issue(user).accessToken();
    String disabledAdminToken = tokenService.issue(disabledAdmin).accessToken();
    disabledAdmin.setStatus(UserStatus.DISABLED);
    users.saveAndFlush(disabledAdmin);

    mockMvc.perform(get("/api/admin/activity-types")).andExpect(status().isUnauthorized());
    mockMvc
        .perform(get("/api/admin/activity-types").header("Authorization", "Bearer " + userToken))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/admin/chronic-conditions").header("Authorization", "Bearer " + userToken))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            get("/api/admin/chronic-conditions")
                .header("Authorization", "Bearer " + disabledAdminToken))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void chronicConditionCrudRulesPrivacyAndC1C2RegressionsWork() throws Exception {
    User admin = createUser("admin-ct02-" + System.nanoTime() + "@example.com", Role.ADMIN, UserStatus.ACTIVE);
    User patient = createUser("patient-ct02-" + System.nanoTime() + "@example.com", Role.USER, UserStatus.ACTIVE);
    String adminToken = tokenService.issue(admin).accessToken();
    String patientToken = tokenService.issue(patient).accessToken();

    // Setup patient health profile
    UserHealthProfile profile = new UserHealthProfile();
    profile.setUserId(patient.getId());
    profile.setGender(Gender.MALE);
    profile.setDob(LocalDate.of(1992, 3, 15));
    profile.setHeightCm(new BigDecimal("172.00"));
    profile.setWeightKg(new BigDecimal("68.00"));
    profile.setActivityLevel(ActivityLevel.MODERATELY_ACTIVE);
    profile.setGoalType(GoalType.MAINTAIN_WEIGHT);
    profile.setWeeklyRateKg(BigDecimal.ZERO);
    profile.setBmr(new BigDecimal("1640.00"));
    profile.setTdee(new BigDecimal("2542.00"));
    profile.setDailyCalorieGoal(new BigDecimal("2542.00"));
    profile.setCarbGrams(new BigDecimal("280.00"));
    profile.setProteinGrams(new BigDecimal("130.00"));
    profile.setFatGrams(new BigDecimal("80.00"));
    profile.setWaterLiters(new BigDecimal("2.50"));
    healthProfiles.saveAndFlush(profile);

    ChronicCondition diabetesT2 = chronicConditions.findByCode("DIABETES_T2").orElseThrow();

    // Patient selects DIABETES_T2 while active
    mockMvc
        .perform(
            put("/api/v1/users/me/chronic-conditions")
                .header("Authorization", "Bearer " + patientToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {"conditions":[{"conditionId":"%s","note":"Theo dõi đường huyết"}]}
                    """.formatted(diabetesT2.getId())))
        .andExpect(status().isOk());

    try {
      // Admin deactivates DIABETES_T2 -> returns affectedUsers >= 1
      mockMvc
          .perform(
              post("/api/admin/chronic-conditions/{id}/deactivate", diabetesT2.getId())
                  .header("Authorization", "Bearer " + adminToken)
                  .contentType(APPLICATION_JSON)
                  .content("{\"reason\":\"Tạm ẩn khỏi danh sách chọn mới\"}"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.data.active").value(false))
          .andExpect(jsonPath("$.data.affectedUsers").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)))
          .andExpect(jsonPath("$.data.hasMenuRules").value(true))
          .andExpect(jsonPath("$.data.menuRuleEffect").value("HARD_FILTER"));

      // Public list hides deactivated condition while preserving DTO shape
      String publicList =
          mockMvc
              .perform(
                  get("/api/v1/chronic-conditions")
                      .header("Authorization", "Bearer " + patientToken))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse()
              .getContentAsString();
      assertThat(publicList).doesNotContain("DIABETES_T2");

      // C1 regression: meal plan generation STILL filters sugar <= 10g/item & <= 25g/day and warns!
      String genJson =
          mockMvc
              .perform(
                  post("/api/meal-plans/generate")
                      .header("Authorization", "Bearer " + patientToken)
                      .contentType(APPLICATION_JSON)
                      .content("{\"planDate\":\"%s\",\"days\":1}".formatted(LocalDate.now())))
              .andExpect(status().isCreated())
              .andReturn()
              .getResponse()
              .getContentAsString();
      MealPlanResponse plan =
          objectMapper.treeToValue(objectMapper.readTree(genJson).get("data"), MealPlanResponse.class);
      assertThat(plan.medicalWarning()).contains("DIABETES");
      assertThat(plan.totalSugarG()).isLessThanOrEqualTo(new BigDecimal("25.0"));
      for (MealPlanDayResponse day : plan.days()) {
        for (MealPlanSlotResponse slot : day.meals()) {
          for (MealPlanItemResponse item : slot.items()) {
            Food food = foods.findById(item.foodId()).orElseThrow();
            assertThat(food.getSugarPerServing()).isLessThanOrEqualTo(new BigDecimal("10.0"));
          }
        }
      }

      // C1 regression: AI chat context STILL includes deactivated DIABETES_T2
      ChatContextData chatCtx = chatContextProvider.get(patient.getId());
      assertThat(chatCtx.chronicConditions())
          .extracting(ChatContextData.ConditionInfo::code)
          .contains("DIABETES_T2");

      // C2 regression: patient keeps existing deactivated DIABETES_T2 on PUT, cannot add ANOTHER deactivated one
      mockMvc
          .perform(
              put("/api/v1/users/me/chronic-conditions")
                  .header("Authorization", "Bearer " + patientToken)
                  .contentType(APPLICATION_JSON)
                  .content("""
                      {"conditions":[{"conditionId":"%s","note":"Giữ bệnh cũ"}]}
                      """.formatted(diabetesT2.getId())))
          .andExpect(status().isOk());

      // Duplicate conditionId -> 400 VALIDATION_ERROR (not 500)
      mockMvc
          .perform(
              put("/api/v1/users/me/chronic-conditions")
                  .header("Authorization", "Bearer " + patientToken)
                  .contentType(APPLICATION_JSON)
                  .content("""
                      {"conditions":[
                        {"conditionId":"%s","note":"1"},
                        {"conditionId":"%s","note":"2"}
                      ]}
                      """.formatted(diabetesT2.getId(), diabetesT2.getId())))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));
    } finally {
      // Restore DIABETES_T2 active state so seed state remains clean
      int currentVer = chronicConditions.findById(diabetesT2.getId()).orElseThrow().getVersion();
      ChronicCondition restore = chronicConditions.findById(diabetesT2.getId()).orElseThrow();
      if (!restore.isActive()) {
        mockMvc
            .perform(
                post("/api/admin/chronic-conditions/{id}/activate", diabetesT2.getId())
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(APPLICATION_JSON)
                    .content("{\"reason\":\"Khôi phục sau kiểm thử\"}"))
            .andExpect(status().isOk());
      }
      assertThat(currentVer).isGreaterThanOrEqualTo(0);
    }

    // Create new chronic condition -> hasMenuRules=false, newline in name rejected, duplicate code/name -> 409
    String condCode = "LIPID_" + (System.nanoTime() % 100000);
    String condName = "Rối loạn lipid " + System.nanoTime();
    mockMvc
        .perform(
            post("/api/admin/chronic-conditions")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {"code":"%s","name":"Tên\\nxuống dòng","description":"Test"}
                    """.formatted(condCode)))
        .andExpect(status().isBadRequest());

    String createdCond =
        mockMvc
            .perform(
                post("/api/admin/chronic-conditions")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {"code":"%s","name":"%s","description":"Hạn chế chất béo bão hòa"}
                        """.formatted(condCode, condName)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.hasMenuRules").value(false))
            .andExpect(jsonPath("$.data.menuRuleEffect").value("NONE"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID condId = UUID.fromString(objectMapper.readTree(createdCond).path("data").path("id").asText());

    // Duplicate code & case-insensitive name -> 409
    mockMvc
        .perform(
            post("/api/admin/chronic-conditions")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {"code":"%s","name":"Khác tên %d"}
                    """.formatted(condCode, System.nanoTime())))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("CHRONIC_CONDITION_CODE_EXISTS"));

    mockMvc
        .perform(
            post("/api/admin/chronic-conditions")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {"code":"OTHER_%d","name":"%s"}
                    """.formatted(System.nanoTime() % 100000, condName.toUpperCase())))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("CATALOG_NAME_EXISTS"));

    // Optimistic lock conflict on PUT + no-op PUT does not write audit
    long auditBeforeNoOp = auditLogs.count();
    mockMvc
        .perform(
            put("/api/admin/chronic-conditions/{id}", condId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {"version":0,"name":"%s","description":"Hạn chế chất béo bão hòa"}
                    """.formatted(condName)))
        .andExpect(status().isOk());
    assertThat(auditLogs.count()).isEqualTo(auditBeforeNoOp);

    mockMvc
        .perform(
            put("/api/admin/chronic-conditions/{id}", condId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {"version":99,"name":"Tên mới","description":"Desc","reason":"Cập nhật"}
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("VERSION_CONFLICT"));

    // Deactivate new condition -> patient cannot newly add it (C2)
    mockMvc
        .perform(
            post("/api/admin/chronic-conditions/{id}/deactivate", condId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("{\"reason\":\"Tạm ngưng danh mục thử nghiệm\"}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            put("/api/v1/users/me/chronic-conditions")
                .header("Authorization", "Bearer " + patientToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {"conditions":[{"conditionId":"%s","note":"Thử thêm bệnh tắt"}]}
                    """.formatted(condId)))
        .andExpect(status().isBadRequest());
  }

  @Test
  void activityTypeMetPolicyCoreProtectionC4AndAuditTargetKeyWork() throws Exception {
    User admin = createUser("admin-ct01-" + System.nanoTime() + "@example.com", Role.ADMIN, UserStatus.ACTIVE);
    User runner = createUser("runner-ct01-" + System.nanoTime() + "@example.com", Role.USER, UserStatus.ACTIVE);
    String adminToken = tokenService.issue(admin).accessToken();
    String runnerToken = tokenService.issue(runner).accessToken();

    // Seed weight log for runner so activity logging works
    WeightLog wl = new WeightLog();
    wl.setUser(runner);
    wl.setClientUuid(UUID.randomUUID());
    wl.setWeightKg(new BigDecimal("60.0"));
    wl.setLoggedAt(Instant.now().minusSeconds(7200));
    weightLogs.saveAndFlush(wl);

    // Core activity type cannot be deactivated -> 409 ACTIVITY_TYPE_PROTECTED
    mockMvc
        .perform(
            post("/api/admin/activity-types/{code}/deactivate", "RUN_8KMH")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("{\"reason\":\"Thử tắt mã lõi\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("ACTIVITY_TYPE_PROTECTED"));

    // Cannot create activity type with alias key 'WALKING' -> 409 ACTIVITY_TYPE_CODE_EXISTS
    mockMvc
        .perform(
            post("/api/admin/activity-types")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "code": "WALKING",
                      "nameVi": "Đi bộ trùng alias",
                      "category": "SPORT",
                      "metModerate": 4.0,
                      "hasDistance": false
                    }
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("ACTIVITY_TYPE_CODE_EXISTS"));

    // Create custom non-core activity type
    String code = "PADEL_TEST_" + (System.nanoTime() % 10000);
    String nameVi = "Padel thử nghiệm " + System.nanoTime();
    mockMvc
        .perform(
            post("/api/admin/activity-types")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "code": "%s",
                      "nameVi": "%s",
                      "category": "SPORT",
                      "metLight": 4.0,
                      "metModerate": 6.0,
                      "metVigorous": 8.0,
                      "hasDistance": false
                    }
                    """.formatted(code, nameVi)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.data.core").value(false))
        .andExpect(jsonPath("$.data.version").value(0));

    // MET order violation (metLight > metModerate) -> 400 VALIDATION_ERROR
    mockMvc
        .perform(
            put("/api/admin/activity-types/{code}", code)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": 0,
                      "nameVi": "%s",
                      "category": "SPORT",
                      "metLight": 7.0,
                      "metModerate": 6.0,
                      "metVigorous": 8.0,
                      "hasDistance": false,
                      "sortOrder": 99,
                      "reason": "Thử sai thứ tự MET"
                    }
                    """.formatted(nameVi)))
        .andExpect(status().isBadRequest());

    // Category change to WALKING/RUNNING -> 409 CATEGORY_CHANGE_NOT_ALLOWED
    mockMvc
        .perform(
            put("/api/admin/activity-types/{code}", code)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": 0,
                      "nameVi": "%s",
                      "category": "RUNNING",
                      "metLight": 4.0,
                      "metModerate": 6.0,
                      "metVigorous": 8.0,
                      "hasDistance": false,
                      "sortOrder": 99
                    }
                    """.formatted(nameVi)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("CATEGORY_CHANGE_NOT_ALLOWED"));

    // User logs an activity with old MET 6.0
    Instant startedAt = Instant.now().minusSeconds(3600);
    String logResp =
        mockMvc
            .perform(
                post("/api/activities")
                    .header("Authorization", "Bearer " + runnerToken)
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {
                          "clientUuid": "%s",
                          "activityType": "%s",
                          "intensity": "MODERATE",
                          "startedAt": "%s",
                          "durationMin": 30
                        }
                        """.formatted(UUID.randomUUID(), code, startedAt)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.met").value(6.0))
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID logId = UUID.fromString(objectMapper.readTree(logResp).path("data").path("id").asText());

    // Large MET change (> 30%: 6.0 -> 9.0) without confirmLargeChange -> 422 MET_CHANGE_NEEDS_CONFIRMATION
    mockMvc
        .perform(
            put("/api/admin/activity-types/{code}", code)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": 0,
                      "nameVi": "%s",
                      "category": "CARDIO",
                      "metLight": 4.0,
                      "metModerate": 9.0,
                      "metVigorous": 11.0,
                      "hasDistance": false,
                      "sortOrder": 99,
                      "confirmLargeChange": false,
                      "reason": "Cập nhật theo Compendium"
                    }
                    """.formatted(nameVi)))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.error.code").value("MET_CHANGE_NEEDS_CONFIRMATION"));

    // With confirmLargeChange=true -> 200; old log keeps MET 6.0; new log uses MET 9.0
    mockMvc
        .perform(
            put("/api/admin/activity-types/{code}", code)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": 0,
                      "nameVi": "%s",
                      "category": "CARDIO",
                      "metLight": 4.0,
                      "metModerate": 9.0,
                      "metVigorous": 11.0,
                      "hasDistance": false,
                      "sortOrder": 99,
                      "confirmLargeChange": true,
                      "reason": "Cập nhật theo Compendium"
                    }
                    """.formatted(nameVi)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.metModerate").value(9.0))
        .andExpect(jsonPath("$.data.version").value(1));

    assertThat(activityLogs.findById(logId).orElseThrow().getMet()).isEqualByComparingTo("6.0");

    // Usage stats on detail & list with includeUsage=true
    mockMvc
        .perform(
            get("/api/admin/activity-types/{code}", code)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.usageCount").value(1))
        .andExpect(jsonPath("$.data.distinctUsers").value(1));

    // Deactivate non-core type -> C4: user can still update note of existing log, but cannot switch another log to it
    mockMvc
        .perform(
            post("/api/admin/activity-types/{code}/deactivate", code)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("{\"reason\":\"Ẩn môn thử nghiệm\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.active").value(false));

    mockMvc
        .perform(
            put("/api/activities/{id}", logId)
                .header("Authorization", "Bearer " + runnerToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "activityType": "%s",
                      "intensity": "MODERATE",
                      "startedAt": "%s",
                      "durationMin": 30,
                      "note": "Cập nhật ghi chú sau khi môn bị tắt"
                    }
                    """.formatted(code, startedAt)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.note").value("Cập nhật ghi chú sau khi môn bị tắt"));

    // Creating new log for deactivated type fails with ACTIVITY_TYPE_UNKNOWN
    mockMvc
        .perform(
            post("/api/activities")
                .header("Authorization", "Bearer " + runnerToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "clientUuid": "%s",
                      "activityType": "%s",
                      "intensity": "MODERATE",
                      "startedAt": "%s",
                      "durationMin": 20
                    }
                    """.formatted(UUID.randomUUID(), code, Instant.now().minusSeconds(600))))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("ACTIVITY_TYPE_UNKNOWN"));

    // Audit log queryable by targetKey
    mockMvc
        .perform(
            get("/api/admin/audit-logs")
                .header("Authorization", "Bearer " + adminToken)
                .param("targetKey", code))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(3))
        .andExpect(jsonPath("$.data.items[0].targetKey").value(code));
  }

  @Test
  void adminActivityTypeImageUploadDeleteAndPublicListResolvePresignedUrl() throws Exception {
    User admin = createUser("act-img-admin-" + System.nanoTime() + "@kallo.local", Role.ADMIN, UserStatus.ACTIVE);
    User user = createUser("act-img-user-" + System.nanoTime() + "@kallo.local", Role.USER, UserStatus.ACTIVE);
    String adminToken = tokenService.issue(admin).accessToken();
    String userToken = tokenService.issue(user).accessToken();

    // Seeded WALK_BRISK resolves managed key to presigned URL in public list
    mockMvc
        .perform(get("/api/activity-types").header("Authorization", "Bearer " + userToken))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data[?(@.code=='WALK_BRISK')].imageUrl")
                .value(org.hamcrest.Matchers.hasItem(
                    org.hamcrest.Matchers.containsString("activities/system/walk_brisk/seed.jpg"))));

    // Upload new JPEG for WALK_BRISK
    MockMultipartFile file =
        new MockMultipartFile(
            "file",
            "walk.jpg",
            "image/jpeg",
            new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0});

    mockMvc
        .perform(
            multipart("/api/admin/activity-types/{code}/image", "WALK_BRISK")
                .file(file)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.data.imageUrl")
                .value(org.hamcrest.Matchers.containsString("activities/system/walk_brisk/")));

    String uploadedKey = activityTypes.findById("WALK_BRISK").orElseThrow().getImageUrl();
    assertThat(uploadedKey).startsWith("activities/system/walk_brisk/").endsWith(".jpg");
    verify(storageService).delete("activities/system/walk_brisk/seed.jpg");

    // Delete image -> clears imageUrl and deletes uploaded object
    mockMvc
        .perform(
            delete("/api/admin/activity-types/{code}/image", "WALK_BRISK")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isNoContent());

    assertThat(activityTypes.findById("WALK_BRISK").orElseThrow().getImageUrl()).isNull();
    verify(storageService).delete(uploadedKey);
  }

  private User createUser(String email, Role role, UserStatus status) {
    User u = new User();
    u.setEmail(email);
    u.setPasswordHash(passwordEncoder.encode("Password1"));
    u.setDisplayName("Test User");
    u.setAuthProvider(AuthProvider.LOCAL);
    u.setRole(role);
    u.setEmailVerified(true);
    u.setStatus(status);
    u.setTimezone("Asia/Ho_Chi_Minh");
    return users.saveAndFlush(u);
  }
}
