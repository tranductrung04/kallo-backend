package com.healthcare.kallo.service.admin;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.admin.CreateIngredientRequest;
import com.healthcare.kallo.dto.request.admin.UpdateIngredientRequest;
import com.healthcare.kallo.dto.response.admin.AdminIngredientDetail;
import com.healthcare.kallo.dto.response.admin.AdminIngredientListItem;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.food.Food;
import com.healthcare.kallo.model.food.FoodIngredient;
import com.healthcare.kallo.model.food.Ingredient;
import com.healthcare.kallo.model.food.enums.FoodSource;
import com.healthcare.kallo.repository.food.FoodIngredientRepository;
import com.healthcare.kallo.repository.food.FoodRepository;
import com.healthcare.kallo.repository.food.IngredientRepository;
import com.healthcare.kallo.repository.food.IngredientSpecifications;
import com.healthcare.kallo.repository.profile.UserAllergyRepository;
import com.healthcare.kallo.service.food.FoodNutritionCalculator;
import com.healthcare.kallo.service.food.FoodValidation;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminIngredientService {

  private static final String TARGET_TYPE = "INGREDIENT";

  private final IngredientRepository ingredientRepository;
  private final FoodRepository foodRepository;
  private final FoodIngredientRepository foodIngredientRepository;
  private final UserAllergyRepository userAllergyRepository;
  private final FoodNutritionCalculator nutritionCalculator;
  private final AdminAuditService auditService;

  public AdminIngredientService(
      IngredientRepository ingredientRepository,
      FoodRepository foodRepository,
      FoodIngredientRepository foodIngredientRepository,
      UserAllergyRepository userAllergyRepository,
      FoodNutritionCalculator nutritionCalculator,
      AdminAuditService auditService) {
    this.ingredientRepository = ingredientRepository;
    this.foodRepository = foodRepository;
    this.foodIngredientRepository = foodIngredientRepository;
    this.userAllergyRepository = userAllergyRepository;
    this.nutritionCalculator = nutritionCalculator;
    this.auditService = auditService;
  }

  @Transactional(readOnly = true)
  public PageResponse<AdminIngredientListItem> listIngredients(
      String q, Boolean allergen, Boolean active, int page, int size) {
    if (page < 0 || size < 1 || size > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    if (q != null && q.trim().length() > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    PageRequest pageable =
        PageRequest.of(page, size, Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id")));
    Page<AdminIngredientListItem> result =
        ingredientRepository
            .findAll(IngredientSpecifications.filterShared(q, allergen, active), pageable)
            .map(AdminIngredientService::toListItem);
    return new PageResponse<>(
        result.getContent(),
        result.getNumber(),
        result.getSize(),
        result.getTotalElements(),
        result.getTotalPages());
  }

  @Transactional(readOnly = true)
  public AdminIngredientDetail getDetail(UUID id) {
    Ingredient ingredient = requireSharedIngredient(id);
    return toDetail(ingredient, 0);
  }

  @Transactional
  public AdminIngredientDetail createIngredient(
      UUID actorId, CreateIngredientRequest request, String ipAddress) {
    String code = FoodValidation.normalizeIngredientCode(request.code());
    if (ingredientRepository.existsByCodeAndOwnerUserIdIsNull(code)) {
      throw new BusinessException(ErrorCode.INGREDIENT_CODE_EXISTS);
    }
    FoodValidation.validatePer100gIngredientNutrition(
        request.caloriesPer100g(),
        request.proteinPer100g(),
        request.carbsPer100g(),
        request.fatPer100g(),
        request.sugarPer100g(),
        request.fiberPer100g());

    Ingredient ingredient = new Ingredient();
    ingredient.setCode(code);
    ingredient.setName(request.name().trim());
    ingredient.setCaloriesPer100g(request.caloriesPer100g());
    ingredient.setProteinPer100g(request.proteinPer100g());
    ingredient.setCarbsPer100g(request.carbsPer100g());
    ingredient.setFatPer100g(request.fatPer100g());
    ingredient.setSugarPer100g(request.sugarPer100g());
    ingredient.setFiberPer100g(request.fiberPer100g());
    ingredient.setAllergen(request.isAllergen());
    ingredient.setSource(FoodSource.SYSTEM);
    ingredient.setOwnerUserId(null);
    ingredient.setActive(true);

    Ingredient saved = ingredientRepository.saveAndFlush(ingredient);
    auditService.record(
        actorId,
        AdminAction.INGREDIENT_CREATED,
        TARGET_TYPE,
        saved.getId(),
        null,
        Map.of("after", snapshot(saved)),
        ipAddress);
    return toDetail(saved, 0);
  }

  @Transactional
  public AdminIngredientDetail updateIngredient(
      UUID actorId, UUID id, UpdateIngredientRequest request, String ipAddress) {
    Ingredient ingredient = requireSharedIngredient(id);
    if (!Objects.equals(ingredient.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }

    String code = FoodValidation.normalizeIngredientCode(request.code());
    if (ingredientRepository.existsByCodeAndOwnerUserIdIsNullAndIdNot(code, id)) {
      throw new BusinessException(ErrorCode.INGREDIENT_CODE_EXISTS);
    }
    FoodValidation.validatePer100gIngredientNutrition(
        request.caloriesPer100g(),
        request.proteinPer100g(),
        request.carbsPer100g(),
        request.fatPer100g(),
        request.sugarPer100g(),
        request.fiberPer100g());

    if (ingredient.isAllergen() && !request.isAllergen() && isIngredientInUse(id)) {
      throw new BusinessException(ErrorCode.INGREDIENT_IN_USE);
    }

    Map<String, Object> before = snapshot(ingredient);
    boolean nutritionChanged =
        !decimalEquals(ingredient.getCaloriesPer100g(), request.caloriesPer100g())
            || !decimalEquals(ingredient.getProteinPer100g(), request.proteinPer100g())
            || !decimalEquals(ingredient.getCarbsPer100g(), request.carbsPer100g())
            || !decimalEquals(ingredient.getFatPer100g(), request.fatPer100g())
            || !decimalEquals(ingredient.getSugarPer100g(), request.sugarPer100g())
            || !decimalEquals(ingredient.getFiberPer100g(), request.fiberPer100g());

    ingredient.setCode(code);
    ingredient.setName(request.name().trim());
    ingredient.setCaloriesPer100g(request.caloriesPer100g());
    ingredient.setProteinPer100g(request.proteinPer100g());
    ingredient.setCarbsPer100g(request.carbsPer100g());
    ingredient.setFatPer100g(request.fatPer100g());
    ingredient.setSugarPer100g(request.sugarPer100g());
    ingredient.setFiberPer100g(request.fiberPer100g());
    ingredient.setAllergen(request.isAllergen());

    Ingredient saved = ingredientRepository.saveAndFlush(ingredient);

    int recalculated = 0;
    if (nutritionChanged) {
      recalculated = recalculateAffectedSystemRecipes(id);
    }

    auditService.record(
        actorId,
        AdminAction.INGREDIENT_UPDATED,
        TARGET_TYPE,
        saved.getId(),
        null,
        Map.of(
            "before", before,
            "after", snapshot(saved),
            "recalculatedFoodCount", recalculated),
        ipAddress);
    return toDetail(saved, recalculated);
  }

  @Transactional
  public AdminIngredientDetail deactivateIngredient(
      UUID actorId, UUID id, String reason, String ipAddress) {
    Ingredient ingredient = requireSharedIngredient(id);
    if (isIngredientInUse(id)) {
      throw new BusinessException(ErrorCode.INGREDIENT_IN_USE);
    }
    if (!ingredient.isActive()) {
      return toDetail(ingredient, 0);
    }
    ingredient.setActive(false);
    Ingredient saved = ingredientRepository.saveAndFlush(ingredient);
    auditService.record(
        actorId,
        AdminAction.INGREDIENT_STATUS_CHANGED,
        TARGET_TYPE,
        saved.getId(),
        reason,
        Map.of("from", true, "to", false),
        ipAddress);
    return toDetail(saved, 0);
  }

  @Transactional
  public AdminIngredientDetail activateIngredient(
      UUID actorId, UUID id, String reason, String ipAddress) {
    Ingredient ingredient = requireSharedIngredient(id);
    if (ingredient.isActive()) {
      return toDetail(ingredient, 0);
    }
    ingredient.setActive(true);
    Ingredient saved = ingredientRepository.saveAndFlush(ingredient);
    auditService.record(
        actorId,
        AdminAction.INGREDIENT_STATUS_CHANGED,
        TARGET_TYPE,
        saved.getId(),
        reason,
        Map.of("from", false, "to", true),
        ipAddress);
    return toDetail(saved, 0);
  }

  public int recalculateAffectedSystemRecipes(UUID ingredientId) {
    List<Food> affectedFoods = foodRepository.findAllActiveSharedRecipesByIngredient(ingredientId);
    if (affectedFoods.isEmpty()) {
      return 0;
    }
    List<UUID> foodIds = affectedFoods.stream().map(Food::getId).toList();
    Map<UUID, List<FoodIngredient>> byFoodId =
        foodIngredientRepository.findByFoodIdIn(foodIds).stream()
            .collect(Collectors.groupingBy(fi -> fi.getFood().getId()));
    int count = 0;
    for (Food food : affectedFoods) {
      List<FoodIngredient> items = byFoodId.getOrDefault(food.getId(), List.of());
      if (!items.isEmpty()) {
        nutritionCalculator.recalculateNutritionSnapshot(food, items);
        foodRepository.save(food);
        count++;
      }
    }
    return count;
  }

  private boolean isIngredientInUse(UUID id) {
    return userAllergyRepository.existsByIdIngredientId(id)
        || foodIngredientRepository.existsByIngredientId(id);
  }

  private Ingredient requireSharedIngredient(UUID id) {
    return ingredientRepository
        .findByIdAndOwnerUserIdIsNull(id)
        .orElseThrow(() -> new BusinessException(ErrorCode.INGREDIENT_NOT_FOUND));
  }

  private AdminIngredientDetail toDetail(Ingredient ingredient, int recalculatedCount) {
    long foodCount = foodIngredientRepository.countByIngredientId(ingredient.getId());
    long affectedUserCount = userAllergyRepository.countByIdIngredientId(ingredient.getId());
    return new AdminIngredientDetail(
        ingredient.getId(),
        ingredient.getCode(),
        ingredient.getName(),
        ingredient.getCaloriesPer100g(),
        ingredient.getProteinPer100g(),
        ingredient.getCarbsPer100g(),
        ingredient.getFatPer100g(),
        ingredient.getSugarPer100g(),
        ingredient.getFiberPer100g(),
        ingredient.isAllergen(),
        ingredient.isActive(),
        ingredient.getVersion(),
        foodCount,
        affectedUserCount,
        recalculatedCount,
        ingredient.getCreatedAt(),
        ingredient.getUpdatedAt());
  }

  private static AdminIngredientListItem toListItem(Ingredient ingredient) {
    return new AdminIngredientListItem(
        ingredient.getId(),
        ingredient.getCode(),
        ingredient.getName(),
        ingredient.getCaloriesPer100g(),
        ingredient.getProteinPer100g(),
        ingredient.getCarbsPer100g(),
        ingredient.getFatPer100g(),
        ingredient.getSugarPer100g(),
        ingredient.getFiberPer100g(),
        ingredient.isAllergen(),
        ingredient.isActive(),
        ingredient.getVersion(),
        ingredient.getCreatedAt(),
        ingredient.getUpdatedAt());
  }

  private static Map<String, Object> snapshot(Ingredient i) {
    Map<String, Object> map = new LinkedHashMap<>();
    map.put("code", i.getCode());
    map.put("name", i.getName());
    map.put("caloriesPer100g", i.getCaloriesPer100g());
    map.put("proteinPer100g", i.getProteinPer100g());
    map.put("carbsPer100g", i.getCarbsPer100g());
    map.put("fatPer100g", i.getFatPer100g());
    map.put("sugarPer100g", i.getSugarPer100g());
    map.put("fiberPer100g", i.getFiberPer100g());
    map.put("isAllergen", i.isAllergen());
    map.put("isActive", i.isActive());
    return map;
  }

  private static boolean decimalEquals(BigDecimal a, BigDecimal b) {
    if (a == null && b == null) return true;
    if (a == null || b == null) return false;
    return a.compareTo(b) == 0;
  }
}
