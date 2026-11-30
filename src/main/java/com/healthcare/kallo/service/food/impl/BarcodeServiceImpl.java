package com.healthcare.kallo.service.food.impl;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.dto.response.food.FoodResponse;
import com.healthcare.kallo.model.food.BarcodeMiss;
import com.healthcare.kallo.model.food.Food;
import com.healthcare.kallo.model.food.enums.FoodCategory;
import com.healthcare.kallo.model.food.enums.FoodSource;
import com.healthcare.kallo.model.food.enums.NutritionMode;
import com.healthcare.kallo.repository.food.BarcodeLookupFailureRepository;
import com.healthcare.kallo.repository.food.BarcodeMissRepository;
import com.healthcare.kallo.repository.food.FoodRepository;
import com.healthcare.kallo.service.food.BarcodeMissRecorder;
import com.healthcare.kallo.service.food.BarcodeService;
import com.healthcare.kallo.service.food.FoodNutritionCalculator;
import com.healthcare.kallo.service.food.FoodValidation;
import com.healthcare.kallo.service.food.client.OpenFoodFactsClient;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BarcodeServiceImpl implements BarcodeService {

  private static final Logger log = LoggerFactory.getLogger(BarcodeServiceImpl.class);

  private final FoodRepository foodRepository;
  private final BarcodeMissRepository barcodeMissRepository;
  private final BarcodeLookupFailureRepository failureRepository;
  private final BarcodeMissRecorder barcodeMissRecorder;
  private final OpenFoodFactsClient openFoodFactsClient;
  private final FoodServiceImpl foodService;
  private final FoodNutritionCalculator nutritionCalculator;
  private final Clock clock;

  @Autowired
  public BarcodeServiceImpl(
      FoodRepository foodRepository,
      BarcodeMissRepository barcodeMissRepository,
      BarcodeLookupFailureRepository failureRepository,
      BarcodeMissRecorder barcodeMissRecorder,
      OpenFoodFactsClient openFoodFactsClient,
      FoodServiceImpl foodService,
      FoodNutritionCalculator nutritionCalculator,
      Clock clock) {
    this.foodRepository = foodRepository;
    this.barcodeMissRepository = barcodeMissRepository;
    this.failureRepository = failureRepository;
    this.barcodeMissRecorder = barcodeMissRecorder;
    this.openFoodFactsClient = openFoodFactsClient;
    this.foodService = foodService;
    this.nutritionCalculator = nutritionCalculator;
    this.clock = clock;
  }

  @Override
  @Transactional
  public FoodResponse getFoodByBarcode(UUID currentUserId, String barcode) {
    String normalizedBarcode = FoodValidation.normalizeAndValidateBarcode(barcode);
    if (normalizedBarcode == null) {
      throw new BusinessException(ErrorCode.INVALID_BARCODE);
    }

    // 1. Active shared food hit
    Optional<Food> localFood =
        foodRepository.findByBarcodeAndOwnerUserIdIsNullAndDeletedAtIsNull(normalizedBarcode);
    if (localFood.isPresent()) {
      return foodService.mapToFoodResponse(localFood.get());
    }

    // 2. Hidden shared food exists -> do NOT call Open Food Facts or re-create
    if (foodRepository.existsByBarcodeAndOwnerUserIdIsNullAndDeletedAtIsNotNull(normalizedBarcode)) {
      throw new BusinessException(ErrorCode.BARCODE_NOT_FOUND);
    }

    Instant now = Instant.now(clock);

    // 3. Check active miss cache
    Optional<BarcodeMiss> activeMiss = barcodeMissRepository.findActiveMiss(normalizedBarcode, now);
    if (activeMiss.isPresent()) {
      try {
        barcodeMissRecorder.recordActiveMissHit(normalizedBarcode, now);
      } catch (RuntimeException e) {
        log.warn("Could not increment failure count for {}: {}", normalizedBarcode, e.getMessage());
      }
      throw new BusinessException(ErrorCode.BARCODE_NOT_FOUND);
    }

    // 4. Read-Through to Open Food Facts
    OpenFoodFactsClient.FetchResult result = openFoodFactsClient.fetchProduct(normalizedBarcode);
    return switch (result) {
      case OpenFoodFactsClient.FetchResult.Found found -> {
        OpenFoodFactsClient.OffProductDto dto = found.product();
        Food food = new Food();
        food.setName(dto.name());
        food.setCategory(FoodCategory.OTHER);
        food.setDefaultServingName(dto.defaultServingName());
        food.setDefaultServingGrams(dto.defaultServingGrams());
        food.setCaloriesPer100g(dto.caloriesPer100g());
        food.setProteinPer100g(dto.proteinPer100g());
        food.setCarbsPer100g(dto.carbsPer100g());
        food.setFatPer100g(dto.fatPer100g());
        food.setSugarPer100g(dto.sugarPer100g());
        food.setFiberPer100g(dto.fiberPer100g());
        nutritionCalculator.applyServingNutrition(food);
        food.setImageUrl(dto.imageUrl());
        food.setBarcode(normalizedBarcode);
        food.setSource(FoodSource.OFF);
        food.setNutritionMode(NutritionMode.MANUAL);
        food.setVerified(false);
        food.setSuitableMealTypes(List.of("BREAKFAST", "LUNCH", "DINNER", "SNACK"));

        Food saved = foodRepository.save(food);
        failureRepository.resolveByBarcode(normalizedBarcode, saved.getId());
        yield foodService.mapToFoodResponse(saved);
      }
      case OpenFoodFactsClient.FetchResult.NotFound ignored -> {
        try {
          barcodeMissRecorder.recordNewMiss(
              normalizedBarcode, now, now.plus(7, ChronoUnit.DAYS));
        } catch (RuntimeException e) {
          log.warn("Could not save barcode miss for {}: {}", normalizedBarcode, e.getMessage());
        }
        throw new BusinessException(ErrorCode.BARCODE_NOT_FOUND);
      }
      case OpenFoodFactsClient.FetchResult.Unavailable ignored ->
          throw new BusinessException(ErrorCode.BARCODE_LOOKUP_UNAVAILABLE);
    };
  }
}
