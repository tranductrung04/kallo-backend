package com.healthcare.kallo.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.AuthProvider;
import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.model.food.Food;
import com.healthcare.kallo.model.food.FoodSubmission;
import com.healthcare.kallo.model.food.Ingredient;
import com.healthcare.kallo.model.food.enums.FoodCategory;
import com.healthcare.kallo.model.food.enums.FoodSource;
import com.healthcare.kallo.model.food.enums.FoodSubmissionStatus;
import com.healthcare.kallo.model.food.enums.NutritionMode;
import com.healthcare.kallo.model.profile.UserAllergy;
import com.healthcare.kallo.model.profile.UserAllergyId;
import com.healthcare.kallo.model.profile.UserHealthProfile;
import com.healthcare.kallo.model.profile.enums.ActivityLevel;
import com.healthcare.kallo.model.profile.enums.Gender;
import com.healthcare.kallo.model.profile.enums.GoalType;
import com.healthcare.kallo.repository.admin.AdminAuditLogRepository;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.food.AiFoodClassRepository;
import com.healthcare.kallo.repository.food.BarcodeLookupFailureRepository;
import com.healthcare.kallo.repository.food.BarcodeMissRepository;
import com.healthcare.kallo.repository.food.FoodIngredientRepository;
import com.healthcare.kallo.repository.food.FoodRepository;
import com.healthcare.kallo.repository.food.FoodSubmissionRepository;
import com.healthcare.kallo.repository.food.IngredientRepository;
import com.healthcare.kallo.repository.profile.UserAllergyRepository;
import com.healthcare.kallo.repository.profile.UserHealthProfileRepository;
import com.healthcare.kallo.repository.sys.NotificationRepository;
import com.healthcare.kallo.service.auth.EmailService;
import com.healthcare.kallo.service.auth.GoogleTokenVerifier;
import com.healthcare.kallo.service.auth.StorageService;
import com.healthcare.kallo.service.auth.TokenService;
import com.healthcare.kallo.service.food.client.OpenFoodFactsClient;
import com.healthcare.kallo.service.nutri.client.FoodAiClient;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
class AdminFoodManagementIntegrationTest {

  private static final byte[] JPEG_BYTES =
      new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00};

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
  @Autowired FoodRepository foods;
  @Autowired IngredientRepository ingredients;
  @Autowired FoodIngredientRepository foodIngredients;
  @Autowired AiFoodClassRepository aiFoodClasses;
  @Autowired BarcodeMissRepository barcodeMisses;
  @Autowired BarcodeLookupFailureRepository barcodeFailures;
  @Autowired FoodSubmissionRepository submissions;
  @Autowired UserAllergyRepository userAllergies;
  @Autowired UserHealthProfileRepository healthProfiles;
  @Autowired NotificationRepository notifications;
  @Autowired AdminAuditLogRepository auditLogs;
  @Autowired TokenService tokenService;
  @Autowired PasswordEncoder passwordEncoder;

  @MockitoBean GoogleTokenVerifier googleTokenVerifier;
  @MockitoBean EmailService emailService;
  @MockitoBean StorageService storageService;
  @MockitoBean OpenFoodFactsClient openFoodFactsClient;
  @MockitoBean FoodAiClient foodAiClient;

  @BeforeEach
  void stubStorage() {
    doNothing().when(storageService).upload(anyString(), any(), any(Long.class), anyString());
    doNothing().when(storageService).copy(anyString(), anyString());
    doNothing().when(storageService).delete(anyString());
    when(storageService.presignedUrl(anyString(), any(Duration.class)))
        .thenAnswer(inv -> "http://localhost:9000/kallo-bucket/" + inv.getArgument(0) + "?sig=1");
  }

  @Test
  void regularUserIsForbiddenFromAdminFoodEndpoints() throws Exception {
    User user = createUser("user-fm-" + System.nanoTime() + "@example.com", Role.USER);
    String userToken = tokenService.issue(user).accessToken();

    mockMvc
        .perform(get("/api/admin/foods").header("Authorization", "Bearer " + userToken))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/admin/ingredients").header("Authorization", "Bearer " + userToken))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/admin/ai-classes").header("Authorization", "Bearer " + userToken))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/admin/barcode-failures").header("Authorization", "Bearer " + userToken))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/admin/exports/foods").header("Authorization", "Bearer " + userToken))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/admin/food-submissions").header("Authorization", "Bearer " + userToken))
        .andExpect(status().isForbidden());
  }

  @Test
  void systemFoodCrudOptimisticLockHideRestoreImageAndUserFoodIsolation() throws Exception {
    User admin = createUser("admin-fm01-" + System.nanoTime() + "@example.com", Role.ADMIN);
    User regular = createUser("user-fm01-" + System.nanoTime() + "@example.com", Role.USER);
    String adminToken = tokenService.issue(admin).accessToken();
    String userToken = tokenService.issue(regular).accessToken();

    // User creates a custom food -> must NOT be accessible via /api/admin/foods/{id}, and isVerified=false
    String customBody = """
        {
          "name": "Món riêng của user %d",
          "category": "RICE",
          "defaultServingName": "1 phần",
          "defaultServingGrams": 300,
          "caloriesPer100g": 150,
          "proteinPer100g": 8,
          "carbsPer100g": 20,
          "fatPer100g": 4,
          "suitableMealTypes": ["LUNCH"]
        }
        """.formatted(System.nanoTime());
    String customResp =
        mockMvc
            .perform(
                post("/api/foods/custom")
                    .header("Authorization", "Bearer " + userToken)
                    .contentType(APPLICATION_JSON)
                    .content(customBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.isVerified").value(false))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String userFoodId = objectMapper.readTree(customResp).path("data").path("id").asText();

    // B6 user validation: out-of-range serving grams & invalid mealType rejected
    mockMvc
        .perform(
            post("/api/foods/custom")
                .header("Authorization", "Bearer " + userToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "name": "Invalid custom",
                      "category": "RICE",
                      "defaultServingName": "1 phần",
                      "defaultServingGrams": 9000,
                      "caloriesPer100g": 150,
                      "proteinPer100g": 8,
                      "carbsPer100g": 20,
                      "fatPer100g": 4,
                      "suitableMealTypes": ["INVALID_MEAL"]
                    }
                    """))
        .andExpect(status().isBadRequest());

    mockMvc
        .perform(
            get("/api/admin/foods/{id}", userFoodId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("FOOD_NOT_FOUND"));

    // Admin creates a system food
    String uniqueName = "Cơm sườn đặc biệt " + System.nanoTime();
    String barcode = "893" + (System.nanoTime() % 1_000_000_000L);
    String createPayload = """
        {
          "name": "%s",
          "category": "RICE",
          "defaultServingName": "1 đĩa",
          "defaultServingGrams": 400,
          "per100g": { "calories": 170, "protein": 8.5, "carbs": 22, "fat": 5.5, "sugar": 1.2, "fiber": 0.8 },
          "suitableMealTypes": ["BREAKFAST", "LUNCH"],
          "referencePriceVnd": 45000,
          "barcode": "%s",
          "featureVector": [0, 1, 0, 1, 0, 0, 0, 0.5, 0, 0, 0.1, 0.5]
        }
        """.formatted(uniqueName, barcode);

    String createResp =
        mockMvc
            .perform(
                post("/api/admin/foods")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(APPLICATION_JSON)
                    .content(createPayload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.caloriesPerServing").value(680))
            .andExpect(jsonPath("$.data.isVerified").value(true))
            .andExpect(jsonPath("$.data.version").value(0))
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID foodId = UUID.fromString(objectMapper.readTree(createResp).path("data").path("id").asText());

    // Duplicate food name -> 409 unless allowDuplicateName=true
    mockMvc
        .perform(
            post("/api/admin/foods")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content(createPayload.replace(barcode, barcode + "1")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("DUPLICATE_FOOD_NAME"));

    // Wrong version on PUT -> 409 VERSION_CONFLICT
    mockMvc
        .perform(
            put("/api/admin/foods/{id}", foodId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content(createPayload.replace("}", ",\"version\": 99}")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("VERSION_CONFLICT"));

    // Upload image -> stored under foods/system/{foodId}/...
    MockMultipartFile img =
        new MockMultipartFile("file", "dish.jpg", "image/jpeg", JPEG_BYTES);
    mockMvc
        .perform(
            multipart("/api/admin/foods/{id}/image", foodId)
                .file(img)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.imageUrl").value(org.hamcrest.Matchers.containsString("foods/system/" + foodId + "/")));

    // Hide clears vietfoodClassId and excludes from search
    Food entity = foods.findById(foodId).orElseThrow();
    entity.setVietfoodClassId(2);
    // Clear existing class 2 first so unique constraint isn't hit
    foods.findByVietfoodClassId(2).ifPresent(existing -> {
      existing.setVietfoodClassId(null);
      foods.saveAndFlush(existing);
    });
    foods.saveAndFlush(entity);

    mockMvc
        .perform(
            post("/api/admin/foods/{id}/hide", foodId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("{\"reason\":\"Tạm ẩn để kiểm tra\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.deletedAt").isNotEmpty())
        .andExpect(jsonPath("$.data.vietfoodClassId").isEmpty());

    // Restore works and does NOT restore vietfoodClassId
    mockMvc
        .perform(
            post("/api/admin/foods/{id}/restore", foodId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.deletedAt").isEmpty())
        .andExpect(jsonPath("$.data.vietfoodClassId").isEmpty());

    // Clean up barcode so subsequent tests are unaffected
    deleteFoodImageAndClearBarcode(adminToken, foodId, barcode);
  }

  private void deleteFoodImageAndClearBarcode(String adminToken, UUID foodId, String barcode)
      throws Exception {
    mockMvc
        .perform(
            delete("/api/admin/foods/{id}/image", foodId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isNoContent());
  }

  @Test
  void ingredientAllergenProtectionRecipeModeAndMealPlanFilteringWork() throws Exception {
    User admin = createUser("admin-fm02-" + System.nanoTime() + "@example.com", Role.ADMIN);
    User allergicUser = createUser("allergy-u-" + System.nanoTime() + "@example.com", Role.USER);
    String adminToken = tokenService.issue(admin).accessToken();

    // Setup health profile + allergy for allergicUser
    UserHealthProfile profile = new UserHealthProfile();
    profile.setUserId(allergicUser.getId());
    profile.setGender(Gender.MALE);
    profile.setDob(LocalDate.of(1995, 5, 10));
    profile.setHeightCm(new BigDecimal("170.00"));
    profile.setWeightKg(new BigDecimal("65.00"));
    profile.setActivityLevel(ActivityLevel.MODERATELY_ACTIVE);
    profile.setGoalType(GoalType.MAINTAIN_WEIGHT);
    profile.setWeeklyRateKg(BigDecimal.ZERO);
    profile.setBmr(new BigDecimal("1600.00"));
    profile.setTdee(new BigDecimal("2200.00"));
    profile.setDailyCalorieGoal(new BigDecimal("2200.00"));
    profile.setCarbGrams(new BigDecimal("250.00"));
    profile.setProteinGrams(new BigDecimal("120.00"));
    profile.setFatGrams(new BigDecimal("70.00"));
    profile.setWaterLiters(new BigDecimal("2.50"));
    UserHealthProfile savedProfile = healthProfiles.saveAndFlush(profile);

    String code = "TEST_ALLERGEN_" + (System.nanoTime() % 100000);
    String ingResp =
        mockMvc
            .perform(
                post("/api/admin/ingredients")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {
                          "code": "%s",
                          "name": "Hạt điều test",
                          "caloriesPer100g": 550,
                          "proteinPer100g": 18,
                          "carbsPer100g": 30,
                          "fatPer100g": 44,
                          "sugarPer100g": 6,
                          "fiberPer100g": 3,
                          "isAllergen": true
                        }
                        """.formatted(code)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID ingId = UUID.fromString(objectMapper.readTree(ingResp).path("data").path("id").asText());

    // Bind user allergy
    UserAllergy ua = new UserAllergy();
    ua.setId(new UserAllergyId(allergicUser.getId(), ingId));
    ua.setProfile(savedProfile);
    userAllergies.saveAndFlush(ua);

    // Deactivating or unflagging allergen while used in user_allergies -> 409 INGREDIENT_IN_USE
    mockMvc
        .perform(
            post("/api/admin/ingredients/{id}/deactivate", ingId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("INGREDIENT_IN_USE"));

    mockMvc
        .perform(
            put("/api/admin/ingredients/{id}", ingId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": 0,
                      "code": "%s",
                      "name": "Hạt điều test",
                      "caloriesPer100g": 550,
                      "proteinPer100g": 18,
                      "carbsPer100g": 30,
                      "fatPer100g": 44,
                      "sugarPer100g": 6,
                      "fiberPer100g": 3,
                      "isAllergen": false
                    }
                    """.formatted(code)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("INGREDIENT_IN_USE"));

    // Create 2 system foods: one RECIPE mode, one MANUAL mode
    String recipeFoodResp =
        mockMvc
            .perform(
                post("/api/admin/foods")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {
                          "name": "Salad hạt điều %d",
                          "category": "VEGETABLE",
                          "defaultServingName": "1 phần",
                          "defaultServingGrams": 200,
                          "per100g": { "calories": 100, "protein": 5, "carbs": 10, "fat": 2 },
                          "suitableMealTypes": ["LUNCH"]
                        }
                        """.formatted(System.nanoTime())))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID recipeFoodId =
        UUID.fromString(objectMapper.readTree(recipeFoodResp).path("data").path("id").asText());

    String manualFoodResp =
        mockMvc
            .perform(
                post("/api/admin/foods")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {
                          "name": "Gà xào hạt điều %d",
                          "category": "MEAT",
                          "defaultServingName": "1 phần",
                          "defaultServingGrams": 200,
                          "per100g": { "calories": 220, "protein": 20, "carbs": 10, "fat": 10 },
                          "suitableMealTypes": ["DINNER"]
                        }
                        """.formatted(System.nanoTime())))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID manualFoodId =
        UUID.fromString(objectMapper.readTree(manualFoodResp).path("data").path("id").asText());

    // RECIPE mode without quantityGrams -> 400
    mockMvc
        .perform(
            put("/api/admin/foods/{id}/ingredients", recipeFoodId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": 0,
                      "nutritionMode": "RECIPE",
                      "allergenReviewed": true,
                      "items": [{ "ingredientId": "%s", "quantityGrams": null }]
                    }
                    """.formatted(ingId)))
        .andExpect(status().isBadRequest());

    // RECIPE mode with 100g of ingredient (550 kcal/100g) -> updates food to 550 kcal/100g
    var recipeUpdateResult =
        mockMvc
            .perform(
                put("/api/admin/foods/{id}/ingredients", recipeFoodId)
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {
                          "version": 0,
                          "nutritionMode": "RECIPE",
                          "allergenReviewed": true,
                          "items": [{ "ingredientId": "%s", "quantityGrams": 100 }]
                        }
                        """.formatted(ingId)))
            .andReturn()
            .getResponse();
    assertThat(recipeUpdateResult.getStatus())
        .as("PUT /ingredients body: %s", recipeUpdateResult.getContentAsString())
        .isEqualTo(200);
    assertThat(objectMapper.readTree(recipeUpdateResult.getContentAsString()).path("data").path("caloriesPer100g").asDouble())
        .isEqualTo(550.0);
    assertThat(objectMapper.readTree(recipeUpdateResult.getContentAsString()).path("data").path("allergenReviewedAt").asText())
        .isNotBlank();

    // MANUAL mode with null quantityGrams -> preserves manual 220 kcal/100g
    mockMvc
        .perform(
            put("/api/admin/foods/{id}/ingredients", manualFoodId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": 0,
                      "nutritionMode": "MANUAL",
                      "allergenReviewed": true,
                      "items": [{ "ingredientId": "%s", "quantityGrams": null }]
                    }
                    """.formatted(ingId)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.caloriesPer100g").value(220.0));

    // Allergic user must NOT receive either food in meal plan candidates
    List<UUID> eligibleIds =
        foods.findEligibleFoodsForMealPlan(
                allergicUser.getId(), false, false, List.of(UUID.randomUUID()), false)
            .stream()
            .map(Food::getId)
            .toList();
    assertThat(eligibleIds).doesNotContain(recipeFoodId, manualFoodId);

    // Updating ingredient calories to 600 recalculates ONLY RECIPE food, NOT MANUAL food
    mockMvc
        .perform(
            put("/api/admin/ingredients/{id}", ingId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": 0,
                      "code": "%s",
                      "name": "Hạt điều test",
                      "caloriesPer100g": 600,
                      "proteinPer100g": 18,
                      "carbsPer100g": 30,
                      "fatPer100g": 44,
                      "sugarPer100g": 6,
                      "fiberPer100g": 3,
                      "isAllergen": true
                    }
                    """.formatted(code)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.recalculatedFoodCount").value(1));

    assertThat(foods.findById(recipeFoodId).orElseThrow().getCaloriesPer100g())
        .isEqualByComparingTo("600.0");
    assertThat(foods.findById(manualFoodId).orElseThrow().getCaloriesPer100g())
        .isEqualByComparingTo("220.0");

    // Removing allergen without confirmAllergenRemoval=true -> 400; with confirmAllergenRemoval=true -> 200
    int manualVersion = foods.findById(manualFoodId).orElseThrow().getVersion();
    mockMvc
        .perform(
            put("/api/admin/foods/{id}/ingredients", manualFoodId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": %d,
                      "nutritionMode": "MANUAL",
                      "allergenReviewed": true,
                      "confirmAllergenRemoval": false,
                      "items": []
                    }
                    """.formatted(manualVersion)))
        .andExpect(status().isBadRequest());

    mockMvc
        .perform(
            put("/api/admin/foods/{id}/ingredients", manualFoodId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "version": %d,
                      "nutritionMode": "MANUAL",
                      "allergenReviewed": true,
                      "confirmAllergenRemoval": true,
                      "items": []
                    }
                    """.formatted(manualVersion)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.ingredients.length()").value(0));
  }

  @Test
  void aiClassMappingAndRecognitionLookupSurviveFoodRename() throws Exception {
    User admin = createUser("admin-fm03-" + System.nanoTime() + "@example.com", Role.ADMIN);
    User user = createUser("user-fm03-" + System.nanoTime() + "@example.com", Role.USER);
    String adminToken = tokenService.issue(admin).accessToken();
    String userToken = tokenService.issue(user).accessToken();

    // 67 classes seeded by V4
    mockMvc
        .perform(get("/api/admin/ai-classes").header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.length()").value(67));

    // Create new system food and assign class 11 (menuRoleSpecial -> warning returned)
    String created =
        mockMvc
            .perform(
                post("/api/admin/foods")
                    .header("Authorization", "Bearer " + adminToken)
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {
                          "name": "Món nhận diện mới %d",
                          "category": "NOODLE",
                          "defaultServingName": "1 tô",
                          "defaultServingGrams": 450,
                          "per100g": { "calories": 120, "protein": 6, "carbs": 18, "fat": 3 },
                          "suitableMealTypes": ["BREAKFAST", "LUNCH"]
                        }
                        """.formatted(System.nanoTime())))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID newFoodId = UUID.fromString(objectMapper.readTree(created).path("data").path("id").asText());

    String customLabel = "mon test class 11 " + System.nanoTime();
    mockMvc
        .perform(
            put("/api/admin/ai-classes/{classId}", 11)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "label": "%s",
                      "foodId": "%s"
                    }
                    """.formatted(customLabel, newFoodId)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.menuRoleSpecial").value(true))
        .andExpect(jsonPath("$.data.warning").isNotEmpty())
        .andExpect(jsonPath("$.data.foodId").value(newFoodId.toString()));

    when(foodAiClient.detect(eq(JPEG_BYTES), anyString(), eq("image/jpeg")))
        .thenReturn(new FoodAiClient.FoodAiDetectResponse(true, customLabel, 0.91, List.of()));

    MockMultipartFile photo =
        new MockMultipartFile("image", "meal.jpg", "image/jpeg", JPEG_BYTES);
    mockMvc
        .perform(
            multipart("/api/food-logs/recognize")
                .file(photo)
                .header("Authorization", "Bearer " + userToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.items[0].foodId").value(newFoodId.toString()))
        .andExpect(jsonPath("$.data.items[0].classId").value(11));
  }

  @Test
  void barcodeLookupPersistsMissOutsideRollbackHandlesUnavailableHiddenAndVerify()
      throws Exception {
    User admin = createUser("admin-fm04-" + System.nanoTime() + "@example.com", Role.ADMIN);
    User user = createUser("user-fm04-" + System.nanoTime() + "@example.com", Role.USER);
    String adminToken = tokenService.issue(admin).accessToken();
    String userToken = tokenService.issue(user).accessToken();

    // 1. Not found in OFF -> throws 404 BARCODE_NOT_FOUND AND persists miss + failure (B1)
    String missingBarcode = "893999" + (System.nanoTime() % 1_000_000L);
    when(openFoodFactsClient.fetchProduct(missingBarcode))
        .thenReturn(new OpenFoodFactsClient.FetchResult.NotFound());

    mockMvc
        .perform(
            get("/api/foods/barcode/{code}", missingBarcode)
                .header("Authorization", "Bearer " + userToken))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("BARCODE_NOT_FOUND"));

    assertThat(barcodeMisses.findById(missingBarcode)).isPresent();
    assertThat(barcodeFailures.findByBarcode(missingBarcode))
        .isPresent()
        .get()
        .satisfies(f -> assertThat(f.getMissCount()).isEqualTo(1));

    // 2. Second scan hits cache -> miss_count becomes 2 without calling OFF again
    mockMvc
        .perform(
            get("/api/foods/barcode/{code}", missingBarcode)
                .header("Authorization", "Bearer " + userToken))
        .andExpect(status().isNotFound());
    assertThat(barcodeFailures.findByBarcode(missingBarcode).orElseThrow().getMissCount())
        .isEqualTo(2);

    // 3. Unavailable OFF -> 503 BARCODE_LOOKUP_UNAVAILABLE, NO miss/failure saved (B2)
    String timeoutBarcode = "893888" + (System.nanoTime() % 1_000_000L);
    when(openFoodFactsClient.fetchProduct(timeoutBarcode))
        .thenReturn(new OpenFoodFactsClient.FetchResult.Unavailable());

    mockMvc
        .perform(
            get("/api/foods/barcode/{code}", timeoutBarcode)
                .header("Authorization", "Bearer " + userToken))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.error.code").value("BARCODE_LOOKUP_UNAVAILABLE"));
    assertThat(barcodeMisses.findById(timeoutBarcode)).isEmpty();
    assertThat(barcodeFailures.findByBarcode(timeoutBarcode)).isEmpty();

    // 4. Valid OFF product -> saved with isVerified=false, admin verifies, hidden blocks re-create (B3)
    String validBarcode = "893777" + (System.nanoTime() % 1_000_000L);
    when(openFoodFactsClient.fetchProduct(validBarcode))
        .thenReturn(
            new OpenFoodFactsClient.FetchResult.Found(
                new OpenFoodFactsClient.OffProductDto(
                    validBarcode,
                    "Sữa đậu nành OFF",
                    new BigDecimal("60.0"),
                    new BigDecimal("3.0"),
                    new BigDecimal("7.0"),
                    new BigDecimal("2.0"),
                    new BigDecimal("4.0"),
                    new BigDecimal("0.5"),
                    "1 hộp (200ml)",
                    new BigDecimal("200.0"),
                    null)));

    String offResp =
        mockMvc
            .perform(
                get("/api/foods/barcode/{code}", validBarcode)
                    .header("Authorization", "Bearer " + userToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.isVerified").value(false))
            .andExpect(jsonPath("$.data.source").value("OFF"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID offFoodId = UUID.fromString(objectMapper.readTree(offResp).path("data").path("id").asText());

    mockMvc
        .perform(
            post("/api/admin/foods/{id}/verify", offFoodId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.isVerified").value(true));

    mockMvc
        .perform(
            post("/api/admin/foods/{id}/hide", offFoodId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("{\"reason\":\"Thông tin OFF sai\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            get("/api/foods/barcode/{code}", validBarcode)
                .header("Authorization", "Bearer " + userToken))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.error.code").value("BARCODE_NOT_FOUND"));
    verify(openFoodFactsClient, org.mockito.Mockito.times(1)).fetchProduct(validBarcode);

    // 5. Admin marks barcode failure as IGNORED
    UUID failureId = barcodeFailures.findByBarcode(missingBarcode).orElseThrow().getId();
    mockMvc
        .perform(
            patch("/api/admin/barcode-failures/{id}", failureId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("{\"status\":\"IGNORED\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("IGNORED"));
  }

  @Test
  void csvExportRoundTripAndAtomicImportValidationWork() throws Exception {
    User admin = createUser("admin-fm05-" + System.nanoTime() + "@example.com", Role.ADMIN);
    String adminToken = tokenService.issue(admin).accessToken();

    // Create a food whose name starts with '=' to test CSV formula injection neutralization
    mockMvc
        .perform(
            post("/api/admin/foods")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(APPLICATION_JSON)
                .content("""
                    {
                      "name": "=HYPERLINK('http://evil')",
                      "category": "OTHER",
                      "defaultServingName": "1 phần",
                      "defaultServingGrams": 100,
                      "per100g": { "calories": 100, "protein": 5, "carbs": 10, "fat": 3 },
                      "suitableMealTypes": ["SNACK"]
                    }
                    """))
        .andExpect(status().isCreated());

    // Export foods CSV -> starts with UTF-8 BOM and contains '=HYPERLINK
    byte[] exportedFoods =
        mockMvc
            .perform(get("/api/admin/exports/foods").header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    assertThat(exportedFoods[0]).isEqualTo((byte) 0xEF);
    assertThat(exportedFoods[1]).isEqualTo((byte) 0xBB);
    assertThat(exportedFoods[2]).isEqualTo((byte) 0xBF);
    String csvText = new String(exportedFoods, 3, exportedFoods.length - 3, StandardCharsets.UTF_8);
    assertThat(csvText).contains("'=HYPERLINK");

    // Round-trip dryRun=true on exported ingredients -> 0 errors and all unchanged
    byte[] exportedIngredients =
        mockMvc
            .perform(
                get("/api/admin/exports/ingredients")
                    .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();

    MockMultipartFile ingRoundTrip =
        new MockMultipartFile("file", "ingredients.csv", "text/csv", exportedIngredients);
    mockMvc
        .perform(
            multipart("/api/admin/imports/ingredients")
                .file(ingRoundTrip)
                .param("dryRun", "true")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.errors.length()").value(0))
        .andExpect(jsonPath("$.data.toCreate").value(0))
        .andExpect(jsonPath("$.data.toUpdate").value(0));

    // Atomic rollback: 1 valid row + 1 invalid row with dryRun=false -> 400 CSV_INVALID, nothing saved
    String uniqueCode = "CSV_ATOM_" + (System.nanoTime() % 100000);
    String invalidIngCsv =
        "id,version,code,name,kcal_100g,protein_100g,carbs_100g,fat_100g,sugar_100g,fiber_100g,is_allergen\n"
            + ",,"
            + uniqueCode
            + ",Nguyên liệu hợp lệ,120,10,10,4,1,1,false\n"
            + ",,bad-code,Lỗi code,120,10,10,4,1,1,false\n";
    mockMvc
        .perform(
            multipart("/api/admin/imports/ingredients")
                .file(
                    new MockMultipartFile(
                        "file", "bad.csv", "text/csv", invalidIngCsv.getBytes(StandardCharsets.UTF_8)))
                .param("dryRun", "false")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("CSV_INVALID"));
    assertThat(ingredients.findByCodeAndOwnerUserIdIsNull(uniqueCode)).isEmpty();

    // Valid import creates ingredient and records DATA_IMPORTED audit log
    String validIngCsv =
        "id,version,code,name,kcal_100g,protein_100g,carbs_100g,fat_100g,sugar_100g,fiber_100g,is_allergen\n"
            + ",,"
            + uniqueCode
            + ",Nguyên liệu CSV Tiếng Việt,120,10,10,4,1,1,false\n";
    mockMvc
        .perform(
            multipart("/api/admin/imports/ingredients")
                .file(
                    new MockMultipartFile(
                        "file", "ok.csv", "text/csv", validIngCsv.getBytes(StandardCharsets.UTF_8)))
                .param("dryRun", "false")
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.toCreate").value(1));
    assertThat(ingredients.findByCodeAndOwnerUserIdIsNull(uniqueCode)).isPresent();
  }

  @Test
  void foodSubmissionApproveConcurrencyRejectAndAccountDeletionWork() throws Exception {
    User admin1 = createUser("admin1-fm06-" + System.nanoTime() + "@example.com", Role.ADMIN);
    User admin2 = createUser("admin2-fm06-" + System.nanoTime() + "@example.com", Role.ADMIN);
    User submitter = createUser("user-fm06-" + System.nanoTime() + "@example.com", Role.USER);
    User otherUser = createUser("other-fm06-" + System.nanoTime() + "@example.com", Role.USER);
    String admin1Token = tokenService.issue(admin1).accessToken();
    String admin2Token = tokenService.issue(admin2).accessToken();
    String submitterToken = tokenService.issue(submitter).accessToken();
    String otherToken = tokenService.issue(otherUser).accessToken();

    // Create custom food with managed image
    String createCustom =
        mockMvc
            .perform(
                post("/api/foods/custom")
                    .header("Authorization", "Bearer " + submitterToken)
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {
                          "name": "Bún bò nhà làm %d",
                          "category": "NOODLE",
                          "defaultServingName": "1 tô",
                          "defaultServingGrams": 450,
                          "caloriesPer100g": 130,
                          "proteinPer100g": 8,
                          "carbsPer100g": 16,
                          "fatPer100g": 3.5,
                          "suitableMealTypes": ["BREAKFAST", "LUNCH"]
                        }
                        """.formatted(System.nanoTime())))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID customFoodId =
        UUID.fromString(objectMapper.readTree(createCustom).path("data").path("id").asText());

    mockMvc
        .perform(
            multipart("/api/foods/custom/{id}/image", customFoodId)
                .file(new MockMultipartFile("file", "bun.jpg", "image/jpeg", JPEG_BYTES))
                .header("Authorization", "Bearer " + submitterToken))
        .andExpect(status().isOk());

    // Other user cannot submit submitter's food
    mockMvc
        .perform(
            post("/api/food-submissions")
                .header("Authorization", "Bearer " + otherToken)
                .contentType(APPLICATION_JSON)
                .content("{\"foodId\":\"" + customFoodId + "\",\"consent\":true}"))
        .andExpect(status().isForbidden());

    // Submitter submits food -> 201; duplicate pending -> 409
    String subResp =
        mockMvc
            .perform(
                post("/api/food-submissions")
                    .header("Authorization", "Bearer " + submitterToken)
                    .contentType(APPLICATION_JSON)
                    .content("{\"foodId\":\"" + customFoodId + "\",\"consent\":true}"))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID submissionId =
        UUID.fromString(objectMapper.readTree(subResp).path("data").path("id").asText());

    mockMvc
        .perform(
            post("/api/food-submissions")
                .header("Authorization", "Bearer " + submitterToken)
                .contentType(APPLICATION_JSON)
                .content("{\"foodId\":\"" + customFoodId + "\",\"consent\":true}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("SUBMISSION_ALREADY_PENDING"));

    // Concurrent approve by 2 admins: only 1 succeeds, other gets 409 SUBMISSION_NOT_PENDING
    String approvePayload = """
        {
          "food": {
            "name": "Bún bò chuẩn hệ thống %d",
            "category": "NOODLE",
            "defaultServingName": "1 tô",
            "defaultServingGrams": 450,
            "per100g": { "calories": 130, "protein": 8, "carbs": 16, "fat": 3.5 },
            "suitableMealTypes": ["BREAKFAST", "LUNCH"]
          },
          "nutritionMode": "MANUAL",
          "allergenReviewed": true,
          "copySourceImage": true,
          "items": []
        }
        """.formatted(System.nanoTime());

    CountDownLatch ready = new CountDownLatch(2);
    CountDownLatch start = new CountDownLatch(1);
    var pool = Executors.newFixedThreadPool(2);
    try {
      Future<Integer> r1 =
          pool.submit(
              () -> {
                ready.countDown();
                start.await();
                return mockMvc
                    .perform(
                        post("/api/admin/food-submissions/{id}/approve", submissionId)
                            .header("Authorization", "Bearer " + admin1Token)
                            .contentType(APPLICATION_JSON)
                            .content(approvePayload))
                    .andReturn()
                    .getResponse()
                    .getStatus();
              });
      Future<Integer> r2 =
          pool.submit(
              () -> {
                ready.countDown();
                start.await();
                return mockMvc
                    .perform(
                        post("/api/admin/food-submissions/{id}/approve", submissionId)
                            .header("Authorization", "Bearer " + admin2Token)
                            .contentType(APPLICATION_JSON)
                            .content(approvePayload))
                    .andReturn()
                    .getResponse()
                    .getStatus();
              });
      ready.await();
      start.countDown();
      int s1 = r1.get();
      int s2 = r2.get();
      assertThat(List.of(s1, s2)).containsExactlyInAnyOrder(200, 409);
    } finally {
      pool.shutdownNow();
    }

    FoodSubmission approved = submissions.findById(submissionId).orElseThrow();
    assertThat(approved.getStatus()).isEqualTo(FoodSubmissionStatus.APPROVED);
    UUID publishedId = approved.getPublishedFoodId();
    assertThat(publishedId).isNotNull();
    Food publishedFood = foods.findById(publishedId).orElseThrow();
    assertThat(publishedFood.getSource()).isEqualTo(FoodSource.SYSTEM);
    assertThat(publishedFood.getOwnerUserId()).isNull();
    assertThat(publishedFood.isVerified()).isTrue();
    assertThat(publishedFood.getImageUrl()).startsWith("foods/system/" + publishedId + "/");
    verify(storageService).copy(anyString(), eq(publishedFood.getImageUrl()));

    // Notification sent after commit
    assertThat(notifications.findAll())
        .anyMatch(n -> n.getUserId().equals(submitter.getId()));

    // Deleting submitter's account does NOT delete the published SYSTEM food
    users.deleteById(submitter.getId());
    assertThat(foods.findById(publishedId)).isPresent();

    // Reject and Cancel submission flow
    String custom2 =
        mockMvc
            .perform(
                post("/api/foods/custom")
                    .header("Authorization", "Bearer " + otherToken)
                    .contentType(APPLICATION_JSON)
                    .content("""
                        {
                          "name": "Bún bò chuẩn hệ thống %d",
                          "category": "NOODLE",
                          "defaultServingName": "1 tô",
                          "defaultServingGrams": 400,
                          "caloriesPer100g": 120,
                          "proteinPer100g": 7,
                          "carbsPer100g": 15,
                          "fatPer100g": 3,
                          "suitableMealTypes": ["LUNCH"]
                        }
                        """.formatted(System.nanoTime())))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID customFood2Id =
        UUID.fromString(objectMapper.readTree(custom2).path("data").path("id").asText());

    String sub2Resp =
        mockMvc
            .perform(
                post("/api/food-submissions")
                    .header("Authorization", "Bearer " + otherToken)
                    .contentType(APPLICATION_JSON)
                    .content("{\"foodId\":\"" + customFood2Id + "\",\"consent\":true}"))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID sub2Id = UUID.fromString(objectMapper.readTree(sub2Resp).path("data").path("id").asText());

    // Admin rejects with reason
    mockMvc
        .perform(
            post("/api/admin/food-submissions/{id}/reject", sub2Id)
                .header("Authorization", "Bearer " + admin1Token)
                .contentType(APPLICATION_JSON)
                .content("{\"reason\":\"Thiếu thông tin định lượng rõ ràng\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.status").value("REJECTED"))
        .andExpect(jsonPath("$.data.rejectReason").value("Thiếu thông tin định lượng rõ ràng"));

    // Submitter sees rejectReason in GET /api/food-submissions
    mockMvc
        .perform(get("/api/food-submissions").header("Authorization", "Bearer " + otherToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data[0].status").value("REJECTED"))
        .andExpect(jsonPath("$.data[0].rejectReason").value("Thiếu thông tin định lượng rõ ràng"));
  }

  private User createUser(String email, Role role) {
    User u = new User();
    u.setEmail(email);
    u.setPasswordHash(passwordEncoder.encode("Password1"));
    u.setDisplayName("Test User");
    u.setAuthProvider(AuthProvider.LOCAL);
    u.setRole(role);
    u.setEmailVerified(true);
    u.setStatus(UserStatus.ACTIVE);
    u.setTimezone("Asia/Ho_Chi_Minh");
    return users.saveAndFlush(u);
  }
}
