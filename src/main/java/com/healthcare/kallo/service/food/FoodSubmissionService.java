package com.healthcare.kallo.service.food;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.admin.AdminFoodRequest;
import com.healthcare.kallo.dto.request.admin.ApproveFoodSubmissionRequest;
import com.healthcare.kallo.dto.request.admin.RejectFoodSubmissionRequest;
import com.healthcare.kallo.dto.request.admin.UpdateFoodIngredientsRequest;
import com.healthcare.kallo.dto.request.food.CreateFoodSubmissionRequest;
import com.healthcare.kallo.dto.response.admin.AdminFoodDetail;
import com.healthcare.kallo.dto.response.admin.AdminFoodSubmissionDetail;
import com.healthcare.kallo.dto.response.admin.AdminFoodSubmissionDetail.SimilarFoodItem;
import com.healthcare.kallo.dto.response.admin.AdminFoodSubmissionListItem;
import com.healthcare.kallo.dto.response.food.FoodSubmissionResponse;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.food.Food;
import com.healthcare.kallo.model.food.FoodIngredient;
import com.healthcare.kallo.model.food.FoodSubmission;
import com.healthcare.kallo.model.food.Ingredient;
import com.healthcare.kallo.model.food.enums.FoodSource;
import com.healthcare.kallo.model.food.enums.FoodSubmissionStatus;
import com.healthcare.kallo.model.food.enums.NutritionMode;
import com.healthcare.kallo.model.sys.enums.NotificationType;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.food.FoodRepository;
import com.healthcare.kallo.repository.food.FoodSubmissionRepository;
import com.healthcare.kallo.repository.food.IngredientRepository;
import com.healthcare.kallo.service.admin.AdminAuditService;
import com.healthcare.kallo.service.admin.AdminFoodService;
import com.healthcare.kallo.service.sys.NotificationService;
import com.healthcare.kallo.service.sys.NotifyCommand;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class FoodSubmissionService {

  private static final Logger log = LoggerFactory.getLogger(FoodSubmissionService.class);
  private static final int MAX_SUBMISSIONS_PER_DAY = 5;
  private static final String TARGET_TYPE = "FOOD_SUBMISSION";

  private final FoodSubmissionRepository submissionRepository;
  private final FoodRepository foodRepository;
  private final IngredientRepository ingredientRepository;
  private final UserRepository userRepository;
  private final FoodNutritionCalculator nutritionCalculator;
  private final FoodImageStorageService foodImageStorageService;
  private final AdminFoodService adminFoodService;
  private final AdminAuditService auditService;
  private final NotificationService notificationService;
  private final TransactionTemplate requiresNewTx;
  private final Clock clock;

  public FoodSubmissionService(
      FoodSubmissionRepository submissionRepository,
      FoodRepository foodRepository,
      IngredientRepository ingredientRepository,
      UserRepository userRepository,
      FoodNutritionCalculator nutritionCalculator,
      FoodImageStorageService foodImageStorageService,
      AdminFoodService adminFoodService,
      AdminAuditService auditService,
      NotificationService notificationService,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.submissionRepository = submissionRepository;
    this.foodRepository = foodRepository;
    this.ingredientRepository = ingredientRepository;
    this.userRepository = userRepository;
    this.nutritionCalculator = nutritionCalculator;
    this.foodImageStorageService = foodImageStorageService;
    this.adminFoodService = adminFoodService;
    this.auditService = auditService;
    this.notificationService = notificationService;
    TransactionTemplate template = new TransactionTemplate(transactionManager);
    template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.requiresNewTx = template;
    this.clock = clock;
  }

  @Transactional
  public FoodSubmissionResponse submitFood(UUID currentUserId, CreateFoodSubmissionRequest request) {
    if (!Boolean.TRUE.equals(request.consent())) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("consent", "must be accepted"));
    }

    Food food =
        foodRepository
            .findByIdWithIngredients(request.foodId())
            .orElseThrow(() -> new BusinessException(ErrorCode.FOOD_NOT_FOUND));

    if (food.getDeletedAt() != null) {
      throw new BusinessException(ErrorCode.FOOD_NOT_FOUND);
    }
    if (food.getSource() != FoodSource.USER_CUSTOM || !currentUserId.equals(food.getOwnerUserId())) {
      throw new BusinessException(ErrorCode.FORBIDDEN_FOOD_ACCESS);
    }
    if (submissionRepository.existsByFoodIdAndStatus(food.getId(), FoodSubmissionStatus.PENDING)) {
      throw new BusinessException(ErrorCode.SUBMISSION_ALREADY_PENDING);
    }

    Instant now = Instant.now(clock);
    long recentCount =
        submissionRepository.countByUserIdAndCreatedAtAfter(
            currentUserId, now.minus(24, ChronoUnit.HOURS));
    if (recentCount >= MAX_SUBMISSIONS_PER_DAY) {
      throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS);
    }

    FoodSubmission submission = new FoodSubmission();
    submission.setFoodId(food.getId());
    submission.setUserId(currentUserId);
    submission.setStatus(FoodSubmissionStatus.PENDING);
    submission.setSnapshot(buildSnapshot(food));
    submission.setCreatedAt(now);

    FoodSubmission saved = submissionRepository.saveAndFlush(submission);
    return toUserResponse(saved);
  }

  @Transactional(readOnly = true)
  public List<FoodSubmissionResponse> listMySubmissions(UUID currentUserId) {
    return submissionRepository.findByUserIdOrderByCreatedAtDesc(currentUserId).stream()
        .map(FoodSubmissionService::toUserResponse)
        .toList();
  }

  @Transactional
  public void cancelMySubmission(UUID currentUserId, UUID submissionId) {
    FoodSubmission submission =
        submissionRepository
            .findById(submissionId)
            .orElseThrow(() -> new BusinessException(ErrorCode.SUBMISSION_NOT_FOUND));
    if (!currentUserId.equals(submission.getUserId())) {
      throw new BusinessException(ErrorCode.FORBIDDEN_FOOD_ACCESS);
    }
    if (submission.getStatus() != FoodSubmissionStatus.PENDING) {
      throw new BusinessException(ErrorCode.SUBMISSION_NOT_PENDING);
    }
    submission.setStatus(FoodSubmissionStatus.CANCELLED);
    submissionRepository.saveAndFlush(submission);
  }

  @Transactional(readOnly = true)
  public PageResponse<AdminFoodSubmissionListItem> listAdminSubmissions(
      FoodSubmissionStatus status, int page, int size) {
    if (page < 0 || size < 1 || size > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    PageRequest pageable = PageRequest.of(page, size);
    Page<FoodSubmission> result =
        status != null
            ? submissionRepository.findByStatusOrderByCreatedAtAsc(status, pageable)
            : submissionRepository.findAllByOrderByCreatedAtDesc(pageable);

    List<UUID> userIds =
        result.getContent().stream().map(FoodSubmission::getUserId).distinct().toList();
    Map<UUID, String> displayNames =
        userIds.isEmpty()
            ? Map.of()
            : userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, User::getDisplayName));

    List<AdminFoodSubmissionListItem> items =
        result.getContent().stream()
            .map(
                s ->
                    new AdminFoodSubmissionListItem(
                        s.getId(),
                        s.getFoodId(),
                        s.getUserId(),
                        displayNames.getOrDefault(s.getUserId(), ""),
                        extractFoodName(s.getSnapshot()),
                        s.getStatus(),
                        s.getPublishedFoodId(),
                        s.getCreatedAt(),
                        s.getReviewedAt()))
            .toList();

    return new PageResponse<>(
        items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
  }

  @Transactional(readOnly = true)
  public AdminFoodSubmissionDetail getAdminSubmissionDetail(UUID id) {
    FoodSubmission s =
        submissionRepository
            .findById(id)
            .orElseThrow(() -> new BusinessException(ErrorCode.SUBMISSION_NOT_FOUND));
    String userDisplayName =
        userRepository.findById(s.getUserId()).map(User::getDisplayName).orElse("");
    String foodName = extractFoodName(s.getSnapshot());
    List<SimilarFoodItem> similarFoods =
        foodName.isBlank()
            ? List.of()
            : foodRepository.findSimilarActiveSharedFoods(foodName).stream()
                .map(
                    f ->
                        new SimilarFoodItem(
                            f.getId(),
                            f.getName(),
                            f.getCategory(),
                            f.getCaloriesPerServing(),
                            f.getSource(),
                            f.isVerified()))
                .toList();

    Map<String, Object> snapshotView = new LinkedHashMap<>(s.getSnapshot());
    Object rawImageUrl = snapshotView.get("imageUrl");
    if (rawImageUrl instanceof String img && !img.isBlank()) {
      snapshotView.put("resolvedImageUrl", foodImageStorageService.resolveImageUrl(img));
    }

    return new AdminFoodSubmissionDetail(
        s.getId(),
        s.getFoodId(),
        s.getUserId(),
        userDisplayName,
        s.getStatus(),
        snapshotView,
        s.getPublishedFoodId(),
        s.getReviewedBy(),
        s.getReviewedAt(),
        s.getRejectReason(),
        s.getCreatedAt(),
        similarFoods);
  }

  @Transactional
  public AdminFoodDetail approveSubmission(
      UUID actorId,
      UUID submissionId,
      ApproveFoodSubmissionRequest request,
      boolean allowDuplicateName,
      String ipAddress) {
    FoodSubmission submission =
        submissionRepository
            .findByIdForUpdate(submissionId)
            .orElseThrow(() -> new BusinessException(ErrorCode.SUBMISSION_NOT_FOUND));
    if (submission.getStatus() != FoodSubmissionStatus.PENDING) {
      throw new BusinessException(ErrorCode.SUBMISSION_NOT_PENDING);
    }
    if (!Boolean.TRUE.equals(request.allergenReviewed())) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("allergenReviewed", "allergen review confirmation is required before publishing"));
    }

    AdminFoodRequest foodReq = request.food();
    FoodValidation.validateServingGrams(foodReq.defaultServingGrams());
    FoodValidation.validatePer100gNutrition(
        foodReq.per100g().calories(),
        foodReq.per100g().protein(),
        foodReq.per100g().carbs(),
        foodReq.per100g().fat(),
        foodReq.per100g().sugar(),
        foodReq.per100g().fiber());
    List<String> mealTypes = FoodValidation.validateAndNormalizeMealTypes(foodReq.suitableMealTypes());
    List<Double> featureVector =
        FoodValidation.validateAndNormalizeFeatureVector(foodReq.featureVector());
    String barcode = FoodValidation.normalizeAndValidateBarcode(foodReq.barcode());
    String trimmedName = foodReq.name().trim();

    if (barcode != null && foodRepository.existsByBarcodeAndOwnerUserIdIsNullAndDeletedAtIsNull(barcode)) {
      throw new BusinessException(ErrorCode.DUPLICATE_BARCODE);
    }
    if (!allowDuplicateName
        && foodRepository.existsActiveSharedByNormalizedName(trimmedName, null)) {
      throw new BusinessException(ErrorCode.DUPLICATE_FOOD_NAME);
    }

    List<UpdateFoodIngredientsRequest.IngredientLine> lines = request.items();
    if (request.nutritionMode() == NutritionMode.RECIPE && lines.isEmpty()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("items", "RECIPE mode requires at least 1 ingredient"));
    }

    Set<UUID> requestedIds = new HashSet<>();
    for (UpdateFoodIngredientsRequest.IngredientLine line : lines) {
      if (!requestedIds.add(line.ingredientId())) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR,
            Map.of("items", "duplicate ingredientId: " + line.ingredientId()));
      }
      if (request.nutritionMode() == NutritionMode.RECIPE && line.quantityGrams() == null) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR,
            Map.of("items", "quantityGrams is required in RECIPE mode"));
      }
    }

    Map<UUID, Ingredient> ingredientById =
        requestedIds.isEmpty()
            ? Map.of()
            : ingredientRepository.findAllByIds(requestedIds).stream()
                .collect(Collectors.toMap(Ingredient::getId, Function.identity()));
    for (UUID ingId : requestedIds) {
      Ingredient ing = ingredientById.get(ingId);
      if (ing == null || !ing.isActive()) {
        throw new BusinessException(ErrorCode.INGREDIENT_NOT_FOUND);
      }
      if (ing.getOwnerUserId() != null) {
        throw new BusinessException(ErrorCode.FORBIDDEN_INGREDIENT_ACCESS);
      }
    }

    Instant now = Instant.now(clock);
    Food published = new Food();
    published.setName(trimmedName);
    published.setCategory(foodReq.category());
    published.setDefaultServingName(foodReq.defaultServingName().trim());
    published.setDefaultServingGrams(foodReq.defaultServingGrams());
    published.setCaloriesPer100g(foodReq.per100g().calories());
    published.setProteinPer100g(foodReq.per100g().protein());
    published.setCarbsPer100g(foodReq.per100g().carbs());
    published.setFatPer100g(foodReq.per100g().fat());
    published.setSugarPer100g(foodReq.per100g().sugar());
    published.setFiberPer100g(foodReq.per100g().fiber());
    nutritionCalculator.applyServingNutrition(published);
    published.setSuitableMealTypes(mealTypes);
    published.setReferencePriceVnd(foodReq.referencePriceVnd());
    published.setBarcode(barcode);
    published.setFeatureVector(featureVector);
    published.setSource(FoodSource.SYSTEM);
    published.setOwnerUserId(null);
    published.setVerified(true);
    published.setNutritionMode(request.nutritionMode());
    published.setAllergenReviewedAt(now);

    if (foodReq.imageUrl() != null && !foodReq.imageUrl().isBlank()) {
      published.setImageUrl(FoodImageStorageService.normalizeExternalImageUrl(foodReq.imageUrl()));
    }

    Food savedFood = foodRepository.saveAndFlush(published);

    if (Boolean.TRUE.equals(request.copySourceImage())
        && (foodReq.imageUrl() == null || foodReq.imageUrl().isBlank())) {
      String sourceKey = resolveSourceManagedImageKey(submission);
      if (sourceKey != null) {
        String copiedKey = foodImageStorageService.copyToSystemFood(sourceKey, savedFood.getId());
        savedFood.setImageUrl(copiedKey);
        try {
          savedFood = foodRepository.saveAndFlush(savedFood);
        } catch (RuntimeException e) {
          foodImageStorageService.deleteIfManaged(copiedKey);
          throw e;
        }
      }
    }

    if (!lines.isEmpty()) {
      List<FoodIngredient> foodIngredients = new ArrayList<>(lines.size());
      for (UpdateFoodIngredientsRequest.IngredientLine line : lines) {
        Ingredient ing = ingredientById.get(line.ingredientId());
        FoodIngredient fi = new FoodIngredient(savedFood, ing, line.quantityGrams());
        savedFood.getIngredients().add(fi);
        foodIngredients.add(fi);
      }
      if (request.nutritionMode() == NutritionMode.RECIPE) {
        nutritionCalculator.recalculateNutritionSnapshot(savedFood, foodIngredients);
      }
      savedFood = foodRepository.saveAndFlush(savedFood);
    }

    adminFoodService.resolveBarcodeFailureAndCache(savedFood.getBarcode(), savedFood.getId());

    submission.setStatus(FoodSubmissionStatus.APPROVED);
    submission.setPublishedFoodId(savedFood.getId());
    submission.setReviewedBy(actorId);
    submission.setReviewedAt(now);
    submissionRepository.saveAndFlush(submission);

    auditService.record(
        actorId,
        AdminAction.SUBMISSION_APPROVED,
        TARGET_TYPE,
        submission.getId(),
        null,
        Map.of(
            "publishedFoodId", savedFood.getId().toString(),
            "sourceFoodId", submission.getFoodId().toString()),
        ipAddress);

    UUID recipientId = submission.getUserId();
    UUID publishedId = savedFood.getId();
    String publishedName = savedFood.getName();
    UUID subId = submission.getId();
    afterCommit(
        () ->
            notifySafely(
                new NotifyCommand(
                    recipientId,
                    NotificationType.FOOD_SUBMISSION_APPROVED,
                    Map.of("foodName", publishedName),
                    Map.of(
                        "submissionId", subId.toString(),
                        "publishedFoodId", publishedId.toString()),
                    "food-sub-approved-" + subId)));

    return adminFoodService.toDetail(savedFood);
  }

  @Transactional
  public AdminFoodSubmissionDetail rejectSubmission(
      UUID actorId, UUID submissionId, RejectFoodSubmissionRequest request, String ipAddress) {
    FoodSubmission submission =
        submissionRepository
            .findByIdForUpdate(submissionId)
            .orElseThrow(() -> new BusinessException(ErrorCode.SUBMISSION_NOT_FOUND));
    if (submission.getStatus() != FoodSubmissionStatus.PENDING) {
      throw new BusinessException(ErrorCode.SUBMISSION_NOT_PENDING);
    }
    String reason = request.reason().trim();
    if (reason.length() < 5 || reason.length() > 500) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("reason", "size must be between 5 and 500"));
    }

    Instant now = Instant.now(clock);
    submission.setStatus(FoodSubmissionStatus.REJECTED);
    submission.setRejectReason(reason);
    submission.setReviewedBy(actorId);
    submission.setReviewedAt(now);
    submissionRepository.saveAndFlush(submission);

    auditService.record(
        actorId,
        AdminAction.SUBMISSION_REJECTED,
        TARGET_TYPE,
        submission.getId(),
        reason,
        Map.of("sourceFoodId", submission.getFoodId().toString()),
        ipAddress);

    UUID recipientId = submission.getUserId();
    String foodName = extractFoodName(submission.getSnapshot());
    UUID subId = submission.getId();
    afterCommit(
        () ->
            notifySafely(
                new NotifyCommand(
                    recipientId,
                    NotificationType.FOOD_SUBMISSION_REJECTED,
                    Map.of("foodName", foodName, "reason", reason),
                    Map.of("submissionId", subId.toString()),
                    "food-sub-rejected-" + subId)));

    return getAdminSubmissionDetail(submissionId);
  }

  private String resolveSourceManagedImageKey(FoodSubmission submission) {
    String liveImage =
        foodRepository.findById(submission.getFoodId()).map(Food::getImageUrl).orElse(null);
    if (foodImageStorageService.isManagedKey(liveImage)) {
      return liveImage;
    }
    Object snapImage = submission.getSnapshot().get("imageUrl");
    if (snapImage instanceof String s && foodImageStorageService.isManagedKey(s)) {
      return s;
    }
    return null;
  }

  private Map<String, Object> buildSnapshot(Food food) {
    Map<String, Object> snap = new LinkedHashMap<>();
    snap.put("name", food.getName());
    snap.put("category", food.getCategory().name());
    snap.put("defaultServingName", food.getDefaultServingName());
    snap.put("defaultServingGrams", food.getDefaultServingGrams());
    snap.put("caloriesPer100g", food.getCaloriesPer100g());
    snap.put("proteinPer100g", food.getProteinPer100g());
    snap.put("carbsPer100g", food.getCarbsPer100g());
    snap.put("fatPer100g", food.getFatPer100g());
    snap.put("sugarPer100g", food.getSugarPer100g());
    snap.put("fiberPer100g", food.getFiberPer100g());
    snap.put("suitableMealTypes", food.getSuitableMealTypes());
    snap.put("imageUrl", food.getImageUrl());
    snap.put("nutritionMode", food.getNutritionMode().name());
    List<Map<String, Object>> ingList = new ArrayList<>();
    if (food.getIngredients() != null) {
      for (FoodIngredient fi : food.getIngredients()) {
        Ingredient ing = fi.getIngredient();
        if (ing != null) {
          Map<String, Object> item = new LinkedHashMap<>();
          item.put("ingredientId", ing.getId().toString());
          item.put("name", ing.getName());
          item.put("source", ing.getSource().name());
          item.put("isAllergen", ing.isAllergen());
          item.put("quantityGrams", fi.getQuantityGrams());
          ingList.add(item);
        }
      }
    }
    snap.put("ingredients", ingList);
    return snap;
  }

  private static FoodSubmissionResponse toUserResponse(FoodSubmission s) {
    return new FoodSubmissionResponse(
        s.getId(),
        s.getFoodId(),
        extractFoodName(s.getSnapshot()),
        s.getStatus(),
        s.getPublishedFoodId(),
        s.getRejectReason(),
        s.getCreatedAt(),
        s.getReviewedAt());
  }

  private static String extractFoodName(Map<String, Object> snapshot) {
    if (snapshot == null) return "";
    Object val = snapshot.get("name");
    return val != null ? Objects.toString(val, "") : "";
  }

  private void afterCommit(Runnable action) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      action.run();
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            action.run();
          }
        });
  }

  private void notifySafely(NotifyCommand command) {
    try {
      requiresNewTx.executeWithoutResult(status -> notificationService.notify(command));
    } catch (RuntimeException e) {
      log.error("Failed to send food submission notification for {}", command.userId(), e);
    }
  }
}
