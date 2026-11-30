package com.healthcare.kallo.service.admin;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.dto.request.admin.UpdateAiClassRequest;
import com.healthcare.kallo.dto.response.admin.AdminAiClassResponse;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.food.AiFoodClass;
import com.healthcare.kallo.model.food.Food;
import com.healthcare.kallo.repository.food.AiFoodClassRepository;
import com.healthcare.kallo.repository.food.FoodRepository;
import com.healthcare.kallo.service.food.FoodValidation;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminAiClassService {

  private static final String TARGET_TYPE = "AI_CLASS";
  private static final Set<Integer> MENU_ROLE_SPECIAL_CLASSES = Set.of(11, 25, 30, 47, 56);
  private static final String MENU_ROLE_WARNING =
      "This class ID is used for meal plan role classification (11, 25, 30, 47, 56).";

  private final AiFoodClassRepository aiFoodClassRepository;
  private final FoodRepository foodRepository;
  private final AdminAuditService auditService;
  private final Clock clock;

  public AdminAiClassService(
      AiFoodClassRepository aiFoodClassRepository,
      FoodRepository foodRepository,
      AdminAuditService auditService,
      Clock clock) {
    this.aiFoodClassRepository = aiFoodClassRepository;
    this.foodRepository = foodRepository;
    this.auditService = auditService;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public List<AdminAiClassResponse> listAll() {
    List<AiFoodClass> classes = aiFoodClassRepository.findAllByOrderByClassIdAsc();
    List<Integer> classIds = classes.stream().map(AiFoodClass::getClassId).toList();
    Map<Integer, Food> foodByClassId =
        classIds.isEmpty()
            ? Map.of()
            : foodRepository.findByVietfoodClassIdInAndOwnerUserIdIsNullAndDeletedAtIsNull(classIds).stream()
                .collect(Collectors.toMap(Food::getVietfoodClassId, Function.identity(), (a, b) -> a));

    return classes.stream()
        .map(c -> toResponse(c, foodByClassId.get(c.getClassId()), false))
        .toList();
  }

  @Transactional
  public AdminAiClassResponse updateMapping(
      UUID actorId, Integer classId, UpdateAiClassRequest request, String ipAddress) {
    AiFoodClass aiClass =
        aiFoodClassRepository
            .findById(classId)
            .orElseThrow(() -> new BusinessException(ErrorCode.AI_CLASS_NOT_FOUND));

    String normalizedLabel = FoodValidation.normalizeUnaccented(request.label());
    if (normalizedLabel.isBlank() || normalizedLabel.length() > 255) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("label", "must be non-blank and <= 255 chars"));
    }
    if (aiFoodClassRepository.existsByLabelAndClassIdNot(normalizedLabel, classId)) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("label", "AI class label already exists"));
    }

    Food newFood = null;
    if (request.foodId() != null) {
      newFood =
          foodRepository
              .findByIdAndOwnerUserIdIsNull(request.foodId())
              .filter(f -> f.getDeletedAt() == null)
              .orElseThrow(() -> new BusinessException(ErrorCode.FOOD_NOT_FOUND));
    }

    Food oldFood = foodRepository.findByVietfoodClassId(classId).orElse(null);
    UUID oldFoodId = oldFood != null ? oldFood.getId() : null;

    if (oldFood != null && (newFood == null || !oldFood.getId().equals(newFood.getId()))) {
      oldFood.setVietfoodClassId(null);
      foodRepository.saveAndFlush(oldFood);
    }

    if (newFood != null && !Objects.equals(newFood.getVietfoodClassId(), classId)) {
      newFood.setVietfoodClassId(classId);
      newFood = foodRepository.saveAndFlush(newFood);
    }

    String oldLabel = aiClass.getLabel();
    aiClass.setLabel(normalizedLabel);
    aiClass.setUpdatedAt(Instant.now(clock));
    AiFoodClass savedClass = aiFoodClassRepository.saveAndFlush(aiClass);

    UUID auditTargetId =
        newFood != null
            ? newFood.getId()
            : (oldFoodId != null
                ? oldFoodId
                : UUID.nameUUIDFromBytes(("ai-class-" + classId).getBytes(StandardCharsets.UTF_8)));
    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("classId", classId);
    metadata.put("oldFoodId", oldFoodId != null ? oldFoodId.toString() : null);
    metadata.put("newFoodId", newFood != null ? newFood.getId().toString() : null);
    metadata.put("oldLabel", oldLabel);
    metadata.put("newLabel", normalizedLabel);
    metadata.put("menuRoleSpecial", MENU_ROLE_SPECIAL_CLASSES.contains(classId));

    auditService.record(
        actorId, AdminAction.AI_CLASS_MAPPED, TARGET_TYPE, auditTargetId, null, metadata, ipAddress);

    return toResponse(savedClass, newFood, true);
  }

  private static AdminAiClassResponse toResponse(
      AiFoodClass aiClass, Food food, boolean includeWarning) {
    boolean special = MENU_ROLE_SPECIAL_CLASSES.contains(aiClass.getClassId());
    return new AdminAiClassResponse(
        aiClass.getClassId(),
        aiClass.getLabel(),
        food != null ? food.getId() : null,
        food != null ? food.getName() : null,
        special,
        includeWarning && special ? MENU_ROLE_WARNING : null,
        aiClass.getUpdatedAt());
  }
}
