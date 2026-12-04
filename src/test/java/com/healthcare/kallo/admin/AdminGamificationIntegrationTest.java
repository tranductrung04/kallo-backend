package com.healthcare.kallo.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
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
import com.healthcare.kallo.model.game.Badge;
import com.healthcare.kallo.model.game.enums.LeaderboardMetric;
import com.healthcare.kallo.model.game.enums.PointSource;
import com.healthcare.kallo.repository.admin.AdminAuditLogRepository;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.game.BadgeRepository;
import com.healthcare.kallo.repository.game.GameAdjustmentRepository;
import com.healthcare.kallo.repository.game.PointTransactionRepository;
import com.healthcare.kallo.repository.game.StreakDayOverrideRepository;
import com.healthcare.kallo.repository.game.StreakRepository;
import com.healthcare.kallo.repository.game.UserBadgeRepository;
import com.healthcare.kallo.service.auth.EmailService;
import com.healthcare.kallo.service.auth.GoogleTokenVerifier;
import com.healthcare.kallo.service.auth.StorageService;
import com.healthcare.kallo.service.auth.TokenService;
import com.healthcare.kallo.service.game.BadgeService;
import com.healthcare.kallo.service.game.DailyProgress;
import com.healthcare.kallo.service.game.DailyProgressProvider;
import com.healthcare.kallo.service.game.LeaderboardService;
import com.healthcare.kallo.service.game.PointService;
import com.healthcare.kallo.service.game.StreakMaintenanceJob;
import com.healthcare.kallo.service.game.StreakService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Testcontainers
@SpringBootTest(properties = "app.game.admin.adjustments-enabled=true")
@ActiveProfiles("test")
@AutoConfigureMockMvc
class AdminGamificationIntegrationTest {

  private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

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
  @Autowired BadgeRepository badges;
  @Autowired UserBadgeRepository userBadges;
  @Autowired PointTransactionRepository pointTransactions;
  @Autowired StreakRepository streaks;
  @Autowired StreakDayOverrideRepository streakOverrides;
  @Autowired GameAdjustmentRepository gameAdjustments;
  @Autowired AdminAuditLogRepository auditLogs;
  @Autowired TokenService tokenService;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired JdbcTemplate jdbc;
  @Autowired BadgeService badgeService;
  @Autowired PointService pointService;
  @Autowired StreakService streakService;
  @Autowired StreakMaintenanceJob streakMaintenanceJob;
  @Autowired LeaderboardService leaderboardService;

  @MockitoBean GoogleTokenVerifier googleTokenVerifier;
  @MockitoBean EmailService emailService;
  @MockitoBean StorageService storageService;
  @MockitoBean DailyProgressProvider dailyProgressProvider;

  @Test
  void migrationV6ConstraintsSeedDataAndAuthorizationAreEnforced() throws Exception {
    // 1. Seed badges intact
    assertThat(badges.count()).isGreaterThanOrEqualTo(6);
    assertThat(badges.findByCode("FIRST_LOG")).isPresent();
    assertThat(badges.findByCode("WEIGHT_GOAL_REACHED")).isPresent();
    assertThat(badges.findByCode("WEIGHT_GOAL_REACHED").orElseThrow().isActive()).isFalse();

    // 2. V6 indexes & constraints exist
    Integer idxUserBadges =
        jdbc.queryForObject(
            "SELECT count(*) FROM pg_indexes WHERE indexname = 'idx_user_badges_badge'",
            Integer.class);
    Integer idxPointSource =
        jdbc.queryForObject(
            "SELECT count(*) FROM pg_indexes WHERE indexname = 'idx_point_transactions_source'",
            Integer.class);
    Integer chkPoints =
        jdbc.queryForObject(
            "SELECT count(*) FROM pg_constraint WHERE conname = 'chk_point_transactions_points'",
            Integer.class);
    Integer uqAdjust =
        jdbc.queryForObject(
            "SELECT count(*) FROM pg_constraint WHERE conname = 'uq_game_adjustments_request'",
            Integer.class);
    assertThat(idxUserBadges).isEqualTo(1);
    assertThat(idxPointSource).isEqualTo(1);
    assertThat(chkPoints).isEqualTo(1);
    assertThat(uqAdjust).isEqualTo(1);

    // 3. DB CHECK allows negative ONLY for ADMIN_ADJUSTMENT and rejects 0
    User dbUser = createUser("gm-v6-" + System.nanoTime() + "@example.com", Role.USER, UserStatus.ACTIVE);
    assertThat(pointTransactions.insertIfAbsent(dbUser.getId(), -25, "ADMIN_ADJUSTMENT", UUID.randomUUID()))
        .isEqualTo(1);
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () ->
                pointTransactions.insertIfAbsent(
                    dbUser.getId(), -10, "BADGE", UUID.randomUUID()))
        .isInstanceOf(Exception.class);
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () ->
                pointTransactions.insertIfAbsent(
                    dbUser.getId(), 0, "ADMIN_ADJUSTMENT", UUID.randomUUID()))
        .isInstanceOf(Exception.class);

    // 4. Auth across all new endpoints
    String userToken = tokenService.issue(dbUser).accessToken();
    User disabledAdmin =
        createUser("gm-dis-" + System.nanoTime() + "@example.com", Role.ADMIN, UserStatus.ACTIVE);
    String disabledToken = tokenService.issue(disabledAdmin).accessToken();
    disabledAdmin.setStatus(UserStatus.DISABLED);
    users.saveAndFlush(disabledAdmin);

    for (String path :
        List.of(
            "/api/admin/badges",
            "/api/admin/gamification/overview",
            "/api/admin/users/" + dbUser.getId() + "/game")) {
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
  void gm01BadgesLocksVersionConflictAndG4ToG6Work() throws Exception {
    User admin = createUser("gm-adm-01-" + System.nanoTime() + "@example.com", Role.ADMIN, UserStatus.ACTIVE);
    User earner = createUser("gm-usr-01-" + System.nanoTime() + "@example.com", Role.USER, UserStatus.ACTIVE);
    User outsider = createUser("gm-usr-02-" + System.nanoTime() + "@example.com", Role.USER, UserStatus.ACTIVE);
    String adminToken = tokenService.issue(admin).accessToken();
    String earnerToken = tokenService.issue(earner).accessToken();
    String outsiderToken = tokenService.issue(outsider).accessToken();

    // G4: FIRST_LOG threshold=5 rejected
    mockMvc
        .perform(
            post("/api/admin/badges")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "code": "BAD_FIRST_LOG",
                      "name": "Bad First",
                      "description": "Invalid threshold",
                      "ruleType": "FIRST_LOG",
                      "threshold": 5,
                      "points": 10,
                      "active": true
                    }
                    """))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

    // G3: WEIGHT_GOAL_REACHED active -> 409 BADGE_RULE_NOT_SUPPORTED
    mockMvc
        .perform(
            post("/api/admin/badges")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "code": "GOAL_UNSUPPORTED_TEST",
                      "name": "Goal Badge",
                      "description": "Goal reached",
                      "ruleType": "WEIGHT_GOAL_REACHED",
                      "threshold": null,
                      "points": 50,
                      "active": true
                    }
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("BADGE_RULE_NOT_SUPPORTED"));

    // G5: Create badge -> duplicate code returns 409 BADGE_CODE_EXISTS
    String badgeCode = "CUP_" + Math.abs(System.nanoTime() % 100000);
    MvcResult createdBadgeRes =
        mockMvc
            .perform(
                post("/api/admin/badges")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {
                          "code": "%s",
                          "name": "Streak Cup",
                          "description": "Reach a 14-day streak",
                          "iconKey": "cup",
                          "ruleType": "STREAK_DAYS",
                          "threshold": 14,
                          "points": 40,
                          "active": true
                        }
                        """.formatted(badgeCode)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.code").value(badgeCode))
            .andExpect(jsonPath("$.data.ruleSupported").value(true))
            .andReturn();
    JsonNode badgeNode = objectMapper.readTree(createdBadgeRes.getResponse().getContentAsString()).get("data");
    UUID badgeId = UUID.fromString(badgeNode.get("id").asText());
    int badgeVer = badgeNode.get("version").asInt();

    mockMvc
        .perform(
            post("/api/admin/badges")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "code": "%s",
                      "name": "Duplicate Cup",
                      "description": "Duplicate code",
                      "ruleType": "STREAK_DAYS",
                      "threshold": 14,
                      "points": 40,
                      "active": true
                    }
                    """.formatted(badgeCode)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("BADGE_CODE_EXISTS"));

    // PUT ignores code field if sent; no-op keeps version and creates no audit
    mockMvc
        .perform(
            put("/api/admin/badges/" + badgeId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": %d,
                      "code": "MUTATED_CODE",
                      "name": "Streak Cup",
                      "description": "Reach a 14-day streak",
                      "iconKey": "cup",
                      "ruleType": "STREAK_DAYS",
                      "threshold": 14,
                      "points": 40,
                      "active": true,
                      "sortOrder": %d
                    }
                    """.formatted(badgeVer, badgeNode.get("sortOrder").asInt())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.code").value(badgeCode))
        .andExpect(jsonPath("$.data.version").value(badgeVer));

    // Stale version -> 409 VERSION_CONFLICT
    mockMvc
        .perform(
            put("/api/admin/badges/" + badgeId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": 999,
                      "name": "Updated Cup",
                      "description": "Reach a 14-day streak",
                      "iconKey": "cup",
                      "ruleType": "STREAK_DAYS",
                      "threshold": 14,
                      "points": 40,
                      "active": true,
                      "sortOrder": 10
                    }
                    """))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("VERSION_CONFLICT"));

    // Grant badge to earner and verify rule lock
    assertThat(badgeService.grant(earner.getId(), badgeId)).isTrue();

    // Locked rule edit on earned badge -> 409 BADGE_LOCKED
    mockMvc
        .perform(
            put("/api/admin/badges/" + badgeId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": %d,
                      "name": "Streak Cup",
                      "description": "Reach a 14-day streak",
                      "ruleType": "STREAK_DAYS",
                      "threshold": 5,
                      "points": 40,
                      "active": true,
                      "sortOrder": 10,
                      "reason": "Try change earned badge rule"
                    }
                    """.formatted(badgeVer)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("BADGE_LOCKED"));

    // Deactivate badge -> verify G6
    mockMvc
        .perform(
            post("/api/admin/badges/" + badgeId + "/deactivate")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    { "version": %d, "reason": "Retire seasonal badge" }
                    """.formatted(badgeVer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.active").value(false));

    // G6: Earner sees deactivated earned badge; outsider does not
    mockMvc
        .perform(get("/api/badges").header("Authorization", "Bearer " + earnerToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data[?(@.code=='" + badgeCode + "')].earned").value(org.hamcrest.Matchers.contains(true)));
    mockMvc
        .perform(get("/api/badges").header("Authorization", "Bearer " + outsiderToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data[?(@.code=='" + badgeCode + "')]").isEmpty());

    // Verify audit entries exist
    mockMvc
        .perform(
            get("/api/admin/audit-logs")
                .header("Authorization", "Bearer " + adminToken)
                .param("targetKey", badgeCode))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(2));
  }

  @Test
  void gm02StatsMetricsTimezoneAndPrivacyAreAccurate() throws Exception {
    User admin = createUser("gm-adm-02-" + System.nanoTime() + "@example.com", Role.ADMIN, UserStatus.ACTIVE);
    User u1 = createUser("alpha-" + System.nanoTime() + "@example.com", Role.USER, UserStatus.ACTIVE);
    User disabledHolder = createUser("disabled-" + System.nanoTime() + "@example.com", Role.USER, UserStatus.DISABLED);
    String adminToken = tokenService.issue(admin).accessToken();

    Badge statBadge = badges.findByCode("FIRST_LOG").orElseThrow();
    long activeBefore = userBadges.countByBadgeIdAndUserStatus(statBadge.getId(), UserStatus.ACTIVE);
    assertThat(userBadges.insertIfAbsent(u1.getId(), statBadge.getId())).isEqualTo(1);
    assertThat(userBadges.insertIfAbsent(disabledHolder.getId(), statBadge.getId())).isEqualTo(1);

    // Insert ledger points directly with fixed points (not affected by points edits)
    pointService.award(u1.getId(), PointSource.BADGE, statBadge.getId(), 99);

    LocalDate todayVn = LocalDate.now(VN_ZONE);

    // Overview
    mockMvc
        .perform(
            get("/api/admin/gamification/overview")
                .param("days", "7")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.badgeAwardsByDay.length()").value(7));

    // Invalid days
    mockMvc
        .perform(
            get("/api/admin/gamification/overview")
                .param("days", "0")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_PARAMETER"));

    // Badge stats excludes disabled user from activeUsers/holderRate numerator
    MvcResult badgeStatsRes =
        mockMvc
            .perform(
                get("/api/admin/badges/" + statBadge.getId() + "/stats")
                    .param("days", "7")
                    .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.earnedCount").isNumber())
            .andReturn();
    JsonNode bStats = objectMapper.readTree(badgeStatsRes.getResponse().getContentAsString()).get("data");
    long activeUsers = bStats.get("activeUsers").asLong();
    assertThat(bStats.get("holderRate").asDouble())
        .isCloseTo((double) (activeBefore + 1) / activeUsers, org.assertj.core.data.Offset.offset(0.0002));

    // Recipients: from > to -> INVALID_TIME_RANGE, q search & no health fields
    mockMvc
        .perform(
            get("/api/admin/badges/" + statBadge.getId() + "/recipients")
                .param("from", todayVn.toString())
                .param("to", todayVn.minusDays(1).toString())
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("INVALID_TIME_RANGE"));
    mockMvc
        .perform(
            get("/api/admin/badges/" + statBadge.getId() + "/recipients")
                .param("q", "alpha-")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(1))
        .andExpect(jsonPath("$.data.items[0].email").value(u1.getEmail()))
        .andExpect(jsonPath("$.data.items[0].heightCm").doesNotExist());
  }

  @Test
  void gm03PointsAndStreakAdjustmentsConcurrencyIdempotencyAndDurabilityWork() throws Exception {
    User admin = createUser("gm-adm-03-" + System.nanoTime() + "@example.com", Role.ADMIN, UserStatus.ACTIVE);
    User target = createUser("gm-tgt-03-" + System.nanoTime() + "@example.com", Role.USER, UserStatus.ACTIVE);
    // Ensure account created long enough ago for streak date range test
    LocalDate todayVn = LocalDate.now(VN_ZONE);
    Instant tenDaysAgo = todayVn.minusDays(15).atStartOfDay(VN_ZONE).toInstant();
    jdbc.update("UPDATE users SET created_at = ? WHERE id = ?", java.sql.Timestamp.from(tenDaysAgo), target.getId());

    String adminToken = tokenService.issue(admin).accessToken();

    // Self adjustment blocked -> 403
    mockMvc
        .perform(
            post("/api/admin/users/" + admin.getId() + "/game/points-adjustments")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    { "clientRequestId": "%s", "delta": 20, "reason": "Self boost test" }
                    """.formatted(UUID.randomUUID())))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("SELF_ADJUSTMENT_NOT_ALLOWED"));

    // Add +100 points + replay same clientRequestId + reuse with different delta
    UUID reqId1 = UUID.randomUUID();
    String bodyPlus100 = """
        { "clientRequestId": "%s", "delta": 100, "reason": "Manual bonus for event" }
        """.formatted(reqId1);
    mockMvc
        .perform(
            post("/api/admin/users/" + target.getId() + "/game/points-adjustments")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content(bodyPlus100))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.data.after.allTime").value(100))
        .andExpect(jsonPath("$.data.replayed").value(false));

    mockMvc
        .perform(
            post("/api/admin/users/" + target.getId() + "/game/points-adjustments")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content(bodyPlus100))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.replayed").value(true));

    mockMvc
        .perform(
            post("/api/admin/users/" + target.getId() + "/game/points-adjustments")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    { "clientRequestId": "%s", "delta": 50, "reason": "Manual bonus for event" }
                    """.formatted(reqId1)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REUSED"));

    // Negative adjustment exceeding total -> 409 POINTS_WOULD_GO_NEGATIVE
    mockMvc
        .perform(
            post("/api/admin/users/" + target.getId() + "/game/points-adjustments")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    { "clientRequestId": "%s", "delta": -150, "reason": "Over deduct test" }
                    """.formatted(UUID.randomUUID())))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("POINTS_WOULD_GO_NEGATIVE"));

    // Concurrent debit test: two simultaneous -60 adjustments on 100 balance -> 1 succeeds, 1 fails
    ExecutorService pool = Executors.newFixedThreadPool(2);
    CountDownLatch ready = new CountDownLatch(2);
    CountDownLatch start = new CountDownLatch(1);
    Future<Integer> f1 = pool.submit(() -> {
      ready.countDown();
      start.await(5, TimeUnit.SECONDS);
      return mockMvc.perform(
              post("/api/admin/users/" + target.getId() + "/game/points-adjustments")
                  .header("Authorization", "Bearer " + adminToken)
                  .contentType(APPLICATION_JSON)
                  .content("""
                      { "clientRequestId": "%s", "delta": -60, "reason": "Concurrent debit one" }
                      """.formatted(UUID.randomUUID())))
          .andReturn().getResponse().getStatus();
    });
    Future<Integer> f2 = pool.submit(() -> {
      ready.countDown();
      start.await(5, TimeUnit.SECONDS);
      return mockMvc.perform(
              post("/api/admin/users/" + target.getId() + "/game/points-adjustments")
                  .header("Authorization", "Bearer " + adminToken)
                  .contentType(APPLICATION_JSON)
                  .content("""
                      { "clientRequestId": "%s", "delta": -60, "reason": "Concurrent debit two" }
                      """.formatted(UUID.randomUUID())))
          .andReturn().getResponse().getStatus();
    });
    assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
    start.countDown();
    List<Integer> statuses = List.of(f1.get(15, TimeUnit.SECONDS), f2.get(15, TimeUnit.SECONDS));
    pool.shutdown();
    assertThat(statuses).containsExactlyInAnyOrder(201, 409);
    assertThat(pointTransactions.sumAllByUser(target.getId())).isEqualTo(40L);
    assertThat(leaderboardService.valueOf(target.getId(), LeaderboardMetric.POINTS)).isEqualTo(40L);

    // Streak preview & grant 7 days -> grants STREAK_7 badge + survives recompute & jobs!
    when(dailyProgressProvider.findRange(any(), any(), any())).thenReturn(List.of());
    LocalDate grantFrom = todayVn.minusDays(6);
    LocalDate grantTo = todayVn;

    mockMvc
        .perform(
            post("/api/admin/users/" + target.getId() + "/game/streak-adjustments/preview")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    { "op": "GRANT_DAYS", "from": "%s", "to": "%s", "resetLongest": false }
                    """.formatted(grantFrom, grantTo)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.changed").value(true))
        .andExpect(jsonPath("$.data.after.current").value(7))
        .andExpect(jsonPath("$.data.after.longest").value(7))
        .andExpect(jsonPath("$.data.badgesWouldBeGranted[?(@.code=='STREAK_7')]").isNotEmpty());

    UUID streakReqId = UUID.randomUUID();
    mockMvc
        .perform(
            post("/api/admin/users/" + target.getId() + "/game/streak-adjustments")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "clientRequestId": "%s",
                      "op": "GRANT_DAYS",
                      "from": "%s",
                      "to": "%s",
                      "resetLongest": false,
                      "reason": "Backfill 7 missing days"
                    }
                    """.formatted(streakReqId, grantFrom, grantTo)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.data.changed").value(true))
        .andExpect(jsonPath("$.data.after.current").value(7))
        .andExpect(jsonPath("$.data.badgesGranted[?(@.code=='STREAK_7')]").isNotEmpty());

    // Durable across async recompute, nightly job, and hourly expiry reset job!
    streakService.recompute(target.getId());
    streakMaintenanceJob.recomputeActiveStreaks();
    streakMaintenanceJob.resetExpiredStreaks();
    assertThat(streaks.findById(target.getId()).orElseThrow().getCurrentStreak()).isEqualTo(7);

    // No-op GRANT_DAYS on same days -> changed=false, status 200
    mockMvc
        .perform(
            post("/api/admin/users/" + target.getId() + "/game/streak-adjustments")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "clientRequestId": "%s",
                      "op": "GRANT_DAYS",
                      "from": "%s",
                      "to": "%s",
                      "resetLongest": false,
                      "reason": "Noop repeat grant"
                    }
                    """.formatted(UUID.randomUUID(), grantFrom, grantTo)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.changed").value(false));

    // Revoke middle day WITHOUT resetLongest keeps longest=7, lowers current=3
    mockMvc
        .perform(
            post("/api/admin/users/" + target.getId() + "/game/streak-adjustments")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "clientRequestId": "%s",
                      "op": "REVOKE_DAYS",
                      "from": "%s",
                      "to": "%s",
                      "resetLongest": false,
                      "reason": "Revoke invalid day keeping longest"
                    }
                    """.formatted(UUID.randomUUID(), todayVn.minusDays(3), todayVn.minusDays(3))))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.data.after.current").value(3))
        .andExpect(jsonPath("$.data.after.longest").value(7));

    // Revoke another day WITH resetLongest lowers longest too
    mockMvc
        .perform(
            post("/api/admin/users/" + target.getId() + "/game/streak-adjustments")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "clientRequestId": "%s",
                      "op": "REVOKE_DAYS",
                      "from": "%s",
                      "to": "%s",
                      "resetLongest": true,
                      "reason": "Reset longest streak after revoke"
                    }
                    """.formatted(UUID.randomUUID(), todayVn.minusDays(2), todayVn.minusDays(2))))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.data.after.current").value(2))
        .andExpect(jsonPath("$.data.after.longest").value(3));

    // Clear overrides restores natural state (0)
    mockMvc
        .perform(
            post("/api/admin/users/" + target.getId() + "/game/streak-adjustments")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "clientRequestId": "%s",
                      "op": "CLEAR_OVERRIDES",
                      "from": "%s",
                      "to": "%s",
                      "resetLongest": true,
                      "reason": "Clear all manual overrides"
                    }
                    """.formatted(UUID.randomUUID(), grantFrom, grantTo)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.data.after.current").value(0))
        .andExpect(jsonPath("$.data.after.longest").value(0));

    // GET state, ledger, adjustments & verify audit metadata has no email/displayName
    mockMvc
        .perform(
            get("/api/admin/users/" + target.getId() + "/game")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.points.allTime").value(60))
        .andExpect(jsonPath("$.data.badgesEarned").value(1));
    mockMvc
        .perform(
            get("/api/admin/users/" + target.getId() + "/game/point-transactions")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(3));
    mockMvc
        .perform(
            get("/api/admin/users/" + target.getId() + "/game/adjustments")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items.length()").value(6));

    var userAudits = auditLogs.findAll().stream()
        .filter(a -> target.getId().equals(a.getTargetId()))
        .toList();
    assertThat(userAudits).hasSize(6);
    for (var entry : userAudits) {
      assertThat(entry.getTargetType()).isEqualTo("USER");
      assertThat(entry.getMetadata()).doesNotContainKeys("email", "displayName");
    }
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
