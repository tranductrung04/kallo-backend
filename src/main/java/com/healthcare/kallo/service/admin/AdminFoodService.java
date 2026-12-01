package com.healthcare.kallo.service.admin;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.admin.AdminFoodRequest;
import com.healthcare.kallo.dto.request.admin.UpdateFoodIngredientsRequest;
import com.healthcare.kallo.dto.response.admin.AdminFoodDetail;
import com.healthcare.kallo.dto.response.admin.AdminFoodListItem;
import com.healthcare.kallo.dto.response.food.FoodIngredientItemResponse;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.food.Food;
import com.healthcare.kallo.model.food.FoodIngredient;
import com.healthcare.kallo.model.food.Ingredient;
import com.healthcare.kallo.model.food.enums.FoodCategory;
import com.healthcare.kallo.model.food.enums.FoodSource;
import com.healthcare.kallo.model.food.enums.FoodVisibility;
import com.healthcare.kallo.model.food.enums.NutritionMode;
import com.healthcare.kallo.repository.food.BarcodeLookupFailureRepository;
import com.healthcare.kallo.repository.food.BarcodeMissRepository;
import com.healthcare.kallo.repository.food.FoodIngredientRepository;
import com.healthcare.kallo.repository.food.FoodRepository;
import com.healthcare.kallo.repository.food.FoodSpecifications;
import com.healthcare.kallo.repository.food.IngredientRepository;
import com.healthcare.kallo.repository.nutri.UserFoodLogRepository;
import com.healthcare.kallo.repository.plan.MealPlanFoodRepository;
import com.healthcare.kallo.service.food.FoodImageStorageService;
import com.healthcare.kallo.service.food.FoodNutritionCalculator;
import com.healthcare.kallo.service.food.FoodValidation;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AdminFoodService {

  private static final String TARGET_TYPE = "FOOD";
  private static final Set<String> ALLOWED_SORTS = Set.of("name", "updatedAt", "createdAt");

  private final FoodRepository foodRepository;
  private final IngredientRepository ingredientRepository;
  private final FoodIngredientRepository foodIngredientRepository;
  private final MealPlanFoodRepository mealPlanFoodRepository;
  private final UserFoodLogRepository userFoodLogRepository;
  private final BarcodeLookupFailureRepository failureRepository;
  private final BarcodeMissRepository barcodeMissRepository;
  private final FoodNutritionCalculator nutritionCalculator;
  private final FoodImageStorageService foodImageStorageService;
  private final AdminAuditService auditService;
  private final Clock clock;

  public AdminFoodService(
      FoodRepository foodRepository,
      IngredientRepository ingredientRepository,
      FoodIngredientRepository foodIngredientRepository,
      MealPlanFoodRepository mealPlanFoodRepository,
      UserFoodLogRepository userFoodLogRepository,
      BarcodeLookupFailureRepository failureRepository,
      BarcodeMissRepository barcodeMissRepository,
      FoodNutritionCalculator nutritionCalculator,
      FoodImageStorageService foodImageStorageService,
      AdminAuditService auditService,
      Clock clock) {
    this.foodRepository = foodRepository;
    this.ingredientRepository = ingredientRepository;
    this.foodIngredientRepository = foodIngredientRepository;
    this.mealPlanFoodRepository = mealPlanFoodRepository;
    this.userFoodLogRepository = userFoodLogRepository;
    this.failureRepository = failureRepository;
    this.barcodeMissRepository = barcodeMissRepository;
    this.nutritionCalculator = nutritionCalculator;
    this.foodImageStorageService = foodImageStorageService;
    this.auditService = auditService;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public PageResponse<AdminFoodListItem> listFoods(
      String q,
      FoodCategory category,
      FoodSource source,
      FoodVisibility visibility,
      Boolean verified,
      Boolean hasImage,
      Boolean hasPrice,
      Boolean hasIngredients,
      Boolean allergenReviewed,
      Boolean mapped,
      int page,
      int size,
      String sort) {
    if (page < 0 || size < 1 || size > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    if (q != null && q.trim().length() > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    if (source == FoodSource.USER_CUSTOM) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    PageRequest pageable = PageRequest.of(page, size, parseSort(sort));
    Page<Food> result =
        foodRepository.findAll(
            FoodSpecifications.filterShared(
                q,
                category,
                source,
                visibility,
                verified,
                hasImage,
                hasPrice,
                hasIngredients,
                allergenReviewed,
                mapped),
            pageable);

    List<UUID> ids = result.getContent().stream().map(Food::getId).toList();
    Set<UUID> foodsWithIngredients =
        ids.isEmpty()
            ? Set.of()
            : foodIngredientRepository.findByFoodIdIn(ids).stream()
                .map(fi -> fi.getFood().getId())
                .collect(Collectors.toSet());

    List<AdminFoodListItem> items =
        result.getContent().stream()
            .map(
                f ->
                    new AdminFoodListItem(
                        f.getId(),
                        f.getName(),
                        f.getCategory(),
                        f.getSource(),
                        f.getNutritionMode(),
                        f.getDefaultServingName(),
                        f.getDefaultServingGrams(),
                        f.getCaloriesPer100g(),
                        f.getProteinPer100g(),
                        f.getCarbsPer100g(),
                        f.getFatPer100g(),
                        f.getCaloriesPerServing(),
                        f.getReferencePriceVnd(),
                        f.getBarcode(),
                        f.getVietfoodClassId(),
                        foodImageStorageService.resolveImageUrl(f.getImageUrl()),
                        f.isVerified(),
                        foodsWithIngredients.contains(f.getId()),
                        f.getAllergenReviewedAt() != null,
                        f.getDeletedAt() != null,
                        f.getVersion(),
                        f.getCreatedAt(),
                        f.getUpdatedAt()))
            .toList();

    return new PageResponse<>(
        items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
  }

  @Transactional(readOnly = true)
  public AdminFoodDetail getDetail(UUID id) {
    Food food = requireSharedFoodWithIngredients(id);
    return toDetail(food);
  }

  @Transactional
  public AdminFoodDetail createFood(
      UUID actorId, AdminFoodRequest request, boolean allowDuplicateName, String ipAddress) {
    ValidatedFoodFields validated = validateFoodRequest(request, null, allowDuplicateName);

    Food food = new Food();
    applyFoodFields(food, request, validated);
    food.setSource(FoodSource.SYSTEM);
    food.setOwnerUserId(null);
    food.setVerified(true);
    food.setNutritionMode(NutritionMode.MANUAL);
    food.setImageUrl(FoodImageStorageService.normalizeExternalImageUrl(request.imageUrl()));

    Food saved = foodRepository.saveAndFlush(food);
    resolveBarcodeFailureAndCache(saved.getBarcode(), saved.getId());

    auditService.record(
        actorId,
        AdminAction.FOOD_CREATED,
        TARGET_TYPE,
        saved.getId(),
        null,
        Map.of("after", foodSnapshot(saved)),
        ipAddress);
    return toDetail(saved);
  }

  @Transactional
  public AdminFoodDetail updateFood(
      UUID actorId,
      UUID id,
      AdminFoodRequest request,
      boolean allowDuplicateName,
      String ipAddress) {
    if (request.version() == null) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("version", "must not be null"));
    }
    Food food = requireActiveSharedFoodWithIngredients(id);
    if (!Objects.equals(food.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }

    ValidatedFoodFields validated = validateFoodRequest(request, id, allowDuplicateName);
    Map<String, Object> before = foodSnapshot(food);

    applyFoodFields(food, request, validated);
    String previousImageUrl = food.getImageUrl();
    String keyToDelete = resolveUpdatedImageUrl(food, previousImageUrl, request.imageUrl());

    Food saved = foodRepository.saveAndFlush(food);
    if (keyToDelete != null) {
      foodImageStorageService.deleteIfManaged(keyToDelete);
    }
    resolveBarcodeFailureAndCache(saved.getBarcode(), saved.getId());

    Map<String, Object> after = foodSnapshot(saved);
    auditService.record(
        actorId,
        AdminAction.FOOD_UPDATED,
        TARGET_TYPE,
        saved.getId(),
        null,
        diffMetadata(before, after),
        ipAddress);
    return toDetail(saved);
  }

  @Transactional
  public AdminFoodDetail hideFood(UUID actorId, UUID id, String reason, String ipAddress) {
    String normalizedReason = normalizeReason(reason);
    Food food = requireSharedFoodWithIngredients(id);
    if (food.getDeletedAt() != null) {
      return toDetail(food);
    }
    Integer previousClassId = food.getVietfoodClassId();
    food.setDeletedAt(Instant.now(clock));
    food.setVietfoodClassId(null);

    Food saved = foodRepository.saveAndFlush(food);
    Map<String, Object> metadata = new LinkedHashMap<>();
    if (previousClassId != null) {
      metadata.put("previousVietfoodClassId", previousClassId);
    }
    auditService.record(
        actorId,
        AdminAction.FOOD_HIDDEN,
        TARGET_TYPE,
        saved.getId(),
        normalizedReason,
        metadata,
        ipAddress);
    return toDetail(saved);
  }

  @Transactional
  public AdminFoodDetail restoreFood(UUID actorId, UUID id, String ipAddress) {
    Food food = requireSharedFoodWithIngredients(id);
    if (food.getDeletedAt() == null) {
      return toDetail(food);
    }
    if (food.getBarcode() != null
        && foodRepository.existsByBarcodeAndOwnerUserIdIsNullAndDeletedAtIsNullAndIdNot(
            food.getBarcode(), id)) {
      throw new BusinessException(ErrorCode.DUPLICATE_BARCODE);
    }
    food.setDeletedAt(null);
    Food saved = foodRepository.saveAndFlush(food);
    resolveBarcodeFailureAndCache(saved.getBarcode(), saved.getId());
    auditService.record(
        actorId,
        AdminAction.FOOD_RESTORED,
        TARGET_TYPE,
        saved.getId(),
        null,
        Map.of(),
        ipAddress);
    return toDetail(saved);
  }

  @Transactional
  public AdminFoodDetail verifyFood(UUID actorId, UUID id, String ipAddress) {
    Food food = requireActiveSharedFoodWithIngredients(id);
    if (food.isVerified()) {
      return toDetail(food);
    }
    food.setVerified(true);
    Food saved = foodRepository.saveAndFlush(food);
    auditService.record(
        actorId,
        AdminAction.FOOD_VERIFIED,
        TARGET_TYPE,
        saved.getId(),
        null,
        Map.of("source", saved.getSource().name()),
        ipAddress);
    return toDetail(saved);
  }

  @Transactional
  public AdminFoodDetail uploadFoodImage(
      UUID actorId, UUID id, MultipartFile file, String ipAddress) {
    Food food = requireActiveSharedFoodWithIngredients(id);
    String previousImageUrl = food.getImageUrl();
    String newObjectKey = foodImageStorageService.uploadSystemFoodImage(id, file);
    food.setImageUrl(newObjectKey);

    Food saved;
    try {
      saved = foodRepository.saveAndFlush(food);
    } catch (RuntimeException e) {
      foodImageStorageService.deleteIfManaged(newObjectKey);
      throw e;
    }

    if (!newObjectKey.equals(previousImageUrl)) {
      foodImageStorageService.deleteIfManaged(previousImageUrl);
    }
    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("previousImageUrl", previousImageUrl);
    metadata.put("newImageUrl", newObjectKey);
    auditService.record(
        actorId, AdminAction.FOOD_UPDATED, TARGET_TYPE, saved.getId(), null, metadata, ipAddress);
    return toDetail(saved);
  }

  @Transactional
  public void deleteFoodImage(UUID actorId, UUID id, String ipAddress) {
    Food food = requireActiveSharedFoodWithIngredients(id);
    String previousImageUrl = food.getImageUrl();
    if (previousImageUrl == null) {
      return;
    }
    food.setImageUrl(null);
    foodRepository.saveAndFlush(food);
    foodImageStorageService.deleteIfManaged(previousImageUrl);

    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("previousImageUrl", previousImageUrl);
    metadata.put("newImageUrl", null);
    auditService.record(
        actorId, AdminAction.FOOD_UPDATED, TARGET_TYPE, food.getId(), null, metadata, ipAddress);
  }

  @Transactional
  public AdminFoodDetail updateFoodIngredients(
      UUID actorId, UUID id, UpdateFoodIngredientsRequest request, String ipAddress) {
    Food food = requireActiveSharedFoodWithIngredients(id);
    if (!Objects.equals(food.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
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

    // Rule 6.1: removing an allergen ingredient requires explicit two-step confirmation
    boolean removingAllergen =
        food.getIngredients().stream()
            .map(FoodIngredient::getIngredient)
            .filter(Objects::nonNull)
            .filter(Ingredient::isAllergen)
            .anyMatch(ing -> !requestedIds.contains(ing.getId()));
    if (removingAllergen && !Boolean.TRUE.equals(request.confirmAllergenRemoval())) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of(
              "confirmAllergenRemoval",
              "removing an allergen ingredient requires explicit two-step confirmation"));
    }

    List<Map<String, Object>> beforeIngredients = serializeIngredientLines(food.getIngredients());

    food.getIngredients().clear();
    foodRepository.saveAndFlush(food);

    List<FoodIngredient> newItems = new ArrayList<>(lines.size());
    for (UpdateFoodIngredientsRequest.IngredientLine line : lines) {
      Ingredient ing = ingredientById.get(line.ingredientId());
      FoodIngredient fi = new FoodIngredient(food, ing, line.quantityGrams());
      food.getIngredients().add(fi);
      newItems.add(fi);
    }

    food.setNutritionMode(request.nutritionMode());
    food.setAllergenReviewedAt(
        Boolean.TRUE.equals(request.allergenReviewed()) ? Instant.now(clock) : null);

    if (request.nutritionMode() == NutritionMode.RECIPE) {
      nutritionCalculator.recalculateNutritionSnapshot(food, newItems);
    }

    Food saved = foodRepository.saveAndFlush(food);

    auditService.record(
        actorId,
        AdminAction.RECIPE_UPDATED,
        TARGET_TYPE,
        saved.getId(),
        null,
        Map.of(
            "nutritionMode", request.nutritionMode().name(),
            "allergenReviewed", request.allergenReviewed(),
            "before", beforeIngredients,
            "after", serializeIngredientLines(saved.getIngredients())),
        ipAddress);
    return toDetail(saved);
  }

  public void resolveBarcodeFailureAndCache(String barcode, UUID foodId) {
    if (barcode == null || barcode.isBlank()) {
      return;
    }
    failureRepository.resolveByBarcode(barcode, foodId);
    barcodeMissRepository.deleteById(barcode);
  }

  public AdminFoodDetail toDetail(Food food) {
    List<FoodIngredientItemResponse> ingItems = new ArrayList<>();
    List<String> allergenNames = new ArrayList<>();
    if (food.getIngredients() != null) {
      for (FoodIngredient fi : food.getIngredients()) {
        Ingredient ing = fi.getIngredient();
        if (ing != null) {
          ingItems.add(
              new FoodIngredientItemResponse(
                  ing.getId(),
                  ing.getName(),
                  fi.getQuantityGrams(),
                  ing.isAllergen(),
                  ing.getCaloriesPer100g()));
          if (ing.isAllergen()) {
            allergenNames.add(ing.getName());
          }
        }
      }
    }

    long savedMealPlanCount = mealPlanFoodRepository.countSavedMealPlansUsingFood(food.getId());
    long foodLogCount = userFoodLogRepository.countByFoodIdAndDeletedAtIsNull(food.getId());

    return new AdminFoodDetail(
        food.getId(),
        food.getName(),
        food.getCategory(),
        food.getSource(),
        food.getNutritionMode(),
        food.getDefaultServingName(),
        food.getDefaultServingGrams(),
        food.getCaloriesPer100g(),
        food.getProteinPer100g(),
        food.getCarbsPer100g(),
        food.getFatPer100g(),
        food.getSugarPer100g(),
        food.getFiberPer100g(),
        food.getCaloriesPerServing(),
        food.getProteinPerServing(),
        food.getCarbsPerServing(),
        food.getFatPerServing(),
        food.getSugarPerServing(),
        food.getFiberPerServing(),
        foodImageStorageService.resolveImageUrl(food.getImageUrl()),
        food.getBarcode(),
        food.getVietfoodClassId(),
        food.getSuitableMealTypes(),
        food.getReferencePriceVnd(),
        food.getFeatureVector(),
        food.isVerified(),
        food.getAllergenReviewedAt(),
        food.getDeletedAt(),
        food.getVersion(),
        savedMealPlanCount,
        foodLogCount,
        ingItems,
        allergenNames,
        food.getCreatedAt(),
        food.getUpdatedAt());
  }

  private Food requireSharedFoodWithIngredients(UUID id) {
    return foodRepository
        .findSharedByIdWithIngredients(id)
        .orElseThrow(() -> new BusinessException(ErrorCode.FOOD_NOT_FOUND));
  }

  private Food requireActiveSharedFoodWithIngredients(UUID id) {
    Food food = requireSharedFoodWithIngredients(id);
    if (food.getDeletedAt() != null) {
      throw new BusinessException(ErrorCode.FOOD_NOT_FOUND);
    }
    return food;
  }

  private ValidatedFoodFields validateFoodRequest(
      AdminFoodRequest request, UUID excludeId, boolean allowDuplicateName) {
    FoodValidation.validateServingGrams(request.defaultServingGrams());
    FoodValidation.validatePer100gNutrition(
        request.per100g().calories(),
        request.per100g().protein(),
        request.per100g().carbs(),
        request.per100g().fat(),
        request.per100g().sugar(),
        request.per100g().fiber());

    List<String> mealTypes = FoodValidation.validateAndNormalizeMealTypes(request.suitableMealTypes());
    List<Double> featureVector =
        FoodValidation.validateAndNormalizeFeatureVector(request.featureVector());
    String barcode = FoodValidation.normalizeAndValidateBarcode(request.barcode());
    String trimmedName = request.name().trim();

    if (barcode != null) {
      boolean duplicateBarcode =
          excludeId == null
              ? foodRepository.existsByBarcodeAndOwnerUserIdIsNullAndDeletedAtIsNull(barcode)
              : foodRepository.existsByBarcodeAndOwnerUserIdIsNullAndDeletedAtIsNullAndIdNot(
                  barcode, excludeId);
      if (duplicateBarcode) {
        throw new BusinessException(ErrorCode.DUPLICATE_BARCODE);
      }
    }

    if (!allowDuplicateName
        && foodRepository.existsActiveSharedByNormalizedName(trimmedName, excludeId)) {
      throw new BusinessException(ErrorCode.DUPLICATE_FOOD_NAME);
    }

    return new ValidatedFoodFields(trimmedName, mealTypes, featureVector, barcode);
  }

  private void applyFoodFields(
      Food food, AdminFoodRequest request, ValidatedFoodFields validated) {
    food.setName(validated.name());
    food.setCategory(request.category());
    food.setDefaultServingName(request.defaultServingName().trim());
    food.setDefaultServingGrams(request.defaultServingGrams());
    food.setCaloriesPer100g(request.per100g().calories());
    food.setProteinPer100g(request.per100g().protein());
    food.setCarbsPer100g(request.per100g().carbs());
    food.setFatPer100g(request.per100g().fat());
    food.setSugarPer100g(request.per100g().sugar());
    food.setFiberPer100g(request.per100g().fiber());
    nutritionCalculator.applyServingNutrition(food);
    food.setSuitableMealTypes(validated.mealTypes());
    food.setReferencePriceVnd(request.referencePriceVnd());
    food.setBarcode(validated.barcode());
    food.setFeatureVector(validated.featureVector());
  }

  private String resolveUpdatedImageUrl(
      Food food, String previousImageUrl, String requestedImageUrl) {
    if (requestedImageUrl == null) {
      if (foodImageStorageService.isManagedKey(previousImageUrl)) {
        return null;
      }
      food.setImageUrl(null);
      return null;
    }
    if (requestedImageUrl.isBlank()) {
      food.setImageUrl(null);
      return foodImageStorageService.isManagedKey(previousImageUrl) ? previousImageUrl : null;
    }
    if (foodImageStorageService.isPresignedUrlForKey(requestedImageUrl, previousImageUrl)) {
      return null;
    }
    food.setImageUrl(FoodImageStorageService.normalizeExternalImageUrl(requestedImageUrl));
    return foodImageStorageService.isManagedKey(previousImageUrl) ? previousImageUrl : null;
  }

  private static String normalizeReason(String reason) {
    if (reason == null || reason.isBlank()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("reason", "must not be blank"));
    }
    String trimmed = reason.trim();
    if (trimmed.length() > 500) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("reason", "must not exceed 500 characters"));
    }
    return trimmed;
  }

  private static Sort parseSort(String sort) {
    if (sort == null || sort.isBlank()) {
      return Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id"));
    }
    String[] parts = sort.split(",", -1);
    if (parts.length > 2) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    String property = parts[0].trim();
    if (!ALLOWED_SORTS.contains(property)) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    Sort.Direction direction;
    if (parts.length == 1 || parts[1].isBlank()) {
      direction = "name".equals(property) ? Sort.Direction.ASC : Sort.Direction.DESC;
    } else {
      String dir = parts[1].trim().toLowerCase(Locale.ROOT);
      if ("asc".equals(dir)) {
        direction = Sort.Direction.ASC;
      } else if ("desc".equals(dir)) {
        direction = Sort.Direction.DESC;
      } else {
        throw new BusinessException(ErrorCode.INVALID_PARAMETER);
      }
    }
    return Sort.by(new Sort.Order(direction, property), Sort.Order.asc("id"));
  }

  private static List<Map<String, Object>> serializeIngredientLines(List<FoodIngredient> items) {
    if (items == null || items.isEmpty()) {
      return List.of();
    }
    return items.stream()
        .map(
            fi -> {
              Map<String, Object> m = new LinkedHashMap<>();
              if (fi.getIngredient() != null) {
                m.put("ingredientId", fi.getIngredient().getId().toString());
                m.put("name", fi.getIngredient().getName());
                m.put("isAllergen", fi.getIngredient().isAllergen());
              }
              m.put("quantityGrams", fi.getQuantityGrams());
              return m;
            })
        .toList();
  }

  private static Map<String, Object> foodSnapshot(Food f) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("name", f.getName());
    m.put("category", f.getCategory() != null ? f.getCategory().name() : null);
    m.put("defaultServingName", f.getDefaultServingName());
    m.put("defaultServingGrams", f.getDefaultServingGrams());
    m.put("caloriesPer100g", f.getCaloriesPer100g());
    m.put("proteinPer100g", f.getProteinPer100g());
    m.put("carbsPer100g", f.getCarbsPer100g());
    m.put("fatPer100g", f.getFatPer100g());
    m.put("sugarPer100g", f.getSugarPer100g());
    m.put("fiberPer100g", f.getFiberPer100g());
    m.put("suitableMealTypes", f.getSuitableMealTypes());
    m.put("referencePriceVnd", f.getReferencePriceVnd());
    m.put("barcode", f.getBarcode());
    m.put("featureVector", f.getFeatureVector());
    m.put("imageUrl", f.getImageUrl());
    return m;
  }

  private static Map<String, Object> diffMetadata(
      Map<String, Object> before, Map<String, Object> after) {
    Map<String, Object> changedBefore = new LinkedHashMap<>();
    Map<String, Object> changedAfter = new LinkedHashMap<>();
    for (String key : after.keySet()) {
      Object bVal = before.get(key);
      Object aVal = after.get(key);
      if (!Objects.equals(bVal, aVal)) {
        changedBefore.put(key, bVal);
        changedAfter.put(key, aVal);
      }
    }
    Map<String, Object> meta = new HashMap<>();
    meta.put("before", changedBefore);
    meta.put("after", changedAfter);
    return meta;
  }

  private record ValidatedFoodFields(
      String name, List<String> mealTypes, List<Double> featureVector, String barcode) {}
}
