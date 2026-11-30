package com.healthcare.kallo.service.admin;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.admin.UpdateBarcodeFailureRequest;
import com.healthcare.kallo.dto.response.admin.AdminBarcodeFailureResponse;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.food.BarcodeLookupFailure;
import com.healthcare.kallo.model.food.Food;
import com.healthcare.kallo.model.food.enums.BarcodeFailureStatus;
import com.healthcare.kallo.repository.food.BarcodeLookupFailureRepository;
import com.healthcare.kallo.repository.food.FoodRepository;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminBarcodeService {

  private static final String TARGET_TYPE = "BARCODE_FAILURE";

  private final BarcodeLookupFailureRepository failureRepository;
  private final FoodRepository foodRepository;
  private final AdminAuditService auditService;

  public AdminBarcodeService(
      BarcodeLookupFailureRepository failureRepository,
      FoodRepository foodRepository,
      AdminAuditService auditService) {
    this.failureRepository = failureRepository;
    this.foodRepository = foodRepository;
    this.auditService = auditService;
  }

  @Transactional(readOnly = true)
  public PageResponse<AdminBarcodeFailureResponse> listFailures(
      BarcodeFailureStatus status, int page, int size) {
    if (page < 0 || size < 1 || size > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    PageRequest pageable = PageRequest.of(page, size);
    Page<BarcodeLookupFailure> result =
        status != null
            ? failureRepository.findByStatusOrderByMissCountDescLastSeenAtDesc(status, pageable)
            : failureRepository.findAllByOrderByMissCountDescLastSeenAtDesc(pageable);

    List<UUID> foodIds =
        result.getContent().stream()
            .map(BarcodeLookupFailure::getFoodId)
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    Map<UUID, Food> foodById =
        foodIds.isEmpty()
            ? Map.of()
            : foodRepository.findAllById(foodIds).stream()
                .collect(Collectors.toMap(Food::getId, Function.identity()));

    List<AdminBarcodeFailureResponse> items =
        result.getContent().stream()
            .map(f -> toResponse(f, f.getFoodId() != null ? foodById.get(f.getFoodId()) : null))
            .toList();
    return new PageResponse<>(
        items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
  }

  @Transactional
  public AdminBarcodeFailureResponse updateFailure(
      UUID actorId, UUID id, UpdateBarcodeFailureRequest request, String ipAddress) {
    BarcodeLookupFailure failure =
        failureRepository
            .findById(id)
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));

    Food linkedFood = null;
    if (request.foodId() != null) {
      linkedFood =
          foodRepository
              .findByIdAndOwnerUserIdIsNull(request.foodId())
              .filter(f -> f.getDeletedAt() == null)
              .orElseThrow(() -> new BusinessException(ErrorCode.FOOD_NOT_FOUND));
    }

    BarcodeFailureStatus oldStatus = failure.getStatus();
    UUID oldFoodId = failure.getFoodId();

    failure.setStatus(request.status());
    failure.setFoodId(request.foodId());
    BarcodeLookupFailure saved = failureRepository.saveAndFlush(failure);

    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("barcode", saved.getBarcode());
    metadata.put("oldStatus", oldStatus.name());
    metadata.put("newStatus", saved.getStatus().name());
    metadata.put("oldFoodId", oldFoodId != null ? oldFoodId.toString() : null);
    metadata.put("newFoodId", saved.getFoodId() != null ? saved.getFoodId().toString() : null);
    auditService.record(
        actorId, AdminAction.BARCODE_STATUS_CHANGED, TARGET_TYPE, saved.getId(), null, metadata, ipAddress);

    return toResponse(saved, linkedFood);
  }

  private static AdminBarcodeFailureResponse toResponse(BarcodeLookupFailure failure, Food food) {
    return new AdminBarcodeFailureResponse(
        failure.getId(),
        failure.getBarcode(),
        failure.getMissCount(),
        failure.getFirstSeenAt(),
        failure.getLastSeenAt(),
        failure.getStatus(),
        failure.getFoodId(),
        food != null ? food.getName() : null);
  }
}
