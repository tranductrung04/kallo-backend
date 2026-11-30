package com.healthcare.kallo.service.admin;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.dto.response.admin.CsvImportResult;
import com.healthcare.kallo.dto.response.admin.CsvImportResult.CsvRowError;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.food.Food;
import com.healthcare.kallo.model.food.FoodIngredient;
import com.healthcare.kallo.model.food.Ingredient;
import com.healthcare.kallo.model.food.enums.FoodCategory;
import com.healthcare.kallo.model.food.enums.FoodSource;
import com.healthcare.kallo.model.food.enums.NutritionMode;
import com.healthcare.kallo.repository.food.BarcodeLookupFailureRepository;
import com.healthcare.kallo.repository.food.BarcodeMissRepository;
import com.healthcare.kallo.repository.food.FoodIngredientRepository;
import com.healthcare.kallo.repository.food.FoodRepository;
import com.healthcare.kallo.repository.food.IngredientRepository;
import com.healthcare.kallo.service.food.FoodNutritionCalculator;
import com.healthcare.kallo.service.food.FoodValidation;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class CsvImportService {

  private static final long MAX_CSV_BYTES = 2L * 1024 * 1024;
  private static final int MAX_CSV_ROWS = 5_000;
  private static final String TARGET_TYPE = "DATA_IMPORT";

  private static final List<String> FOOD_HEADERS =
      List.of(
          "id",
          "version",
          "name",
          "category",
          "serving_name",
          "serving_grams",
          "kcal_100g",
          "protein_100g",
          "carbs_100g",
          "fat_100g",
          "sugar_100g",
          "fiber_100g",
          "meal_types",
          "price_vnd",
          "barcode",
          "feature_vector");

  private static final List<String> INGREDIENT_HEADERS =
      List.of(
          "id",
          "version",
          "code",
          "name",
          "kcal_100g",
          "protein_100g",
          "carbs_100g",
          "fat_100g",
          "sugar_100g",
          "fiber_100g",
          "is_allergen");

  private static final List<String> FOOD_INGREDIENT_HEADERS =
      List.of("food_id", "ingredient_code", "quantity_grams");

  private final FoodRepository foodRepository;
  private final IngredientRepository ingredientRepository;
  private final FoodIngredientRepository foodIngredientRepository;
  private final BarcodeLookupFailureRepository failureRepository;
  private final BarcodeMissRepository barcodeMissRepository;
  private final FoodNutritionCalculator nutritionCalculator;
  private final AdminIngredientService adminIngredientService;
  private final AdminAuditService auditService;

  public CsvImportService(
      FoodRepository foodRepository,
      IngredientRepository ingredientRepository,
      FoodIngredientRepository foodIngredientRepository,
      BarcodeLookupFailureRepository failureRepository,
      BarcodeMissRepository barcodeMissRepository,
      FoodNutritionCalculator nutritionCalculator,
      AdminIngredientService adminIngredientService,
      AdminAuditService auditService) {
    this.foodRepository = foodRepository;
    this.ingredientRepository = ingredientRepository;
    this.foodIngredientRepository = foodIngredientRepository;
    this.failureRepository = failureRepository;
    this.barcodeMissRepository = barcodeMissRepository;
    this.nutritionCalculator = nutritionCalculator;
    this.adminIngredientService = adminIngredientService;
    this.auditService = auditService;
  }

  @Transactional
  public CsvImportResult importCsv(
      UUID actorId, String type, MultipartFile file, boolean dryRun, String ipAddress) {
    if (!List.of("foods", "ingredients", "food-ingredients").contains(type)) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    byte[] bytes = readBytes(file);
    String sha256 = sha256Hex(bytes);
    List<CSVRecord> records = parseRecords(bytes, expectedHeaders(type));

    CsvImportResult result =
        switch (type) {
          case "foods" -> processFoods(records, dryRun);
          case "ingredients" -> processIngredients(records, dryRun);
          case "food-ingredients" -> processFoodIngredients(records, dryRun);
          default -> throw new BusinessException(ErrorCode.INVALID_PARAMETER);
        };

    if (!dryRun && !result.errors().isEmpty()) {
      throw new BusinessException(ErrorCode.CSV_INVALID, result);
    }

    if (!dryRun) {
      auditService.record(
          actorId,
          AdminAction.DATA_IMPORTED,
          TARGET_TYPE,
          UUID.randomUUID(),
          null,
          Map.of(
              "type", type,
              "toCreate", result.toCreate(),
              "toUpdate", result.toUpdate(),
              "unchanged", result.unchanged(),
              "totalRows", records.size(),
              "sha256", sha256),
          ipAddress);
    }
    return result;
  }

  private CsvImportResult processFoods(List<CSVRecord> records, boolean dryRun) {
    List<CsvRowError> errors = new ArrayList<>();
    List<Food> existingShared = foodRepository.findByOwnerUserIdIsNullOrderByNameAsc();
    Map<UUID, Food> sharedById =
        existingShared.stream().collect(Collectors.toMap(Food::getId, Function.identity()));
    Map<String, UUID> activeBarcodeOwner = new HashMap<>();
    for (Food f : existingShared) {
      if (f.getDeletedAt() == null && f.getBarcode() != null) {
        activeBarcodeOwner.put(f.getBarcode(), f.getId());
      }
    }
    Set<String> seenBarcodesInFile = new HashSet<>();
    Set<UUID> seenIdsInFile = new HashSet<>();

    int toCreate = 0;
    int toUpdate = 0;
    int unchanged = 0;
    List<Food> pendingSaves = new ArrayList<>();

    for (CSVRecord record : records) {
      int rowNum = (int) record.getRecordNumber() + 1;
      int rowErrorsBefore = errors.size();

      UUID id = parseOptionalUuid(record.get("id"), rowNum, "id", errors);
      Integer version = parseOptionalInt(record.get("version"), rowNum, "version", errors);
      String name = trimToNull(record.get("name"));
      if (name == null || name.length() > 255) {
        errors.add(new CsvRowError(rowNum, "name", "must be non-blank and <= 255 chars"));
      }
      FoodCategory category = parseEnum(FoodCategory.class, record.get("category"), rowNum, "category", errors);
      String servingName = trimToNull(record.get("serving_name"));
      if (servingName == null || servingName.length() > 100) {
        errors.add(new CsvRowError(rowNum, "serving_name", "must be non-blank and <= 100 chars"));
      }
      BigDecimal servingGrams = parseDecimal(record.get("serving_grams"), rowNum, "serving_grams", true, errors);
      BigDecimal kcal = parseDecimal(record.get("kcal_100g"), rowNum, "kcal_100g", true, errors);
      BigDecimal protein = parseDecimal(record.get("protein_100g"), rowNum, "protein_100g", true, errors);
      BigDecimal carbs = parseDecimal(record.get("carbs_100g"), rowNum, "carbs_100g", true, errors);
      BigDecimal fat = parseDecimal(record.get("fat_100g"), rowNum, "fat_100g", true, errors);
      BigDecimal sugar = parseOptionalDecimalZero(record.get("sugar_100g"), rowNum, "sugar_100g", errors);
      BigDecimal fiber = parseOptionalDecimalZero(record.get("fiber_100g"), rowNum, "fiber_100g", errors);
      List<String> mealTypes = parsePipeMealTypes(record.get("meal_types"), rowNum, errors);
      Integer priceVnd = parseOptionalInt(record.get("price_vnd"), rowNum, "price_vnd", errors);
      if (priceVnd != null && priceVnd < 0) {
        errors.add(new CsvRowError(rowNum, "price_vnd", "must be >= 0"));
      }
      String barcode = trimToNull(record.get("barcode"));
      if (barcode != null && !FoodValidation.BARCODE_PATTERN.matcher(barcode).matches()) {
        errors.add(new CsvRowError(rowNum, "barcode", "invalid barcode format"));
      }
      List<Double> featureVector = parsePipeFeatureVector(record.get("feature_vector"), rowNum, errors);

      if (servingGrams != null) {
        try {
          FoodValidation.validateServingGrams(servingGrams);
        } catch (BusinessException e) {
          errors.add(new CsvRowError(rowNum, "serving_grams", "must be between 1 and 5000"));
        }
      }
      if (kcal != null && protein != null && carbs != null && fat != null && sugar != null && fiber != null) {
        try {
          FoodValidation.validatePer100gNutrition(kcal, protein, carbs, fat, sugar, fiber);
        } catch (BusinessException e) {
          errors.add(new CsvRowError(rowNum, "kcal_100g", e.getDetails().toString()));
        }
      }

      if (barcode != null) {
        if (!seenBarcodesInFile.add(barcode)) {
          errors.add(new CsvRowError(rowNum, "barcode", "duplicate barcode in CSV file"));
        } else {
          UUID existingOwner = activeBarcodeOwner.get(barcode);
          if (existingOwner != null && !existingOwner.equals(id)) {
            errors.add(new CsvRowError(rowNum, "barcode", "barcode already used by another active food"));
          }
        }
      }

      Food target = null;
      if (id != null) {
        if (!seenIdsInFile.add(id)) {
          errors.add(new CsvRowError(rowNum, "id", "duplicate id in CSV file"));
        } else {
          target = sharedById.get(id);
          if (target == null || target.getDeletedAt() != null) {
            errors.add(new CsvRowError(rowNum, "id", "active shared food not found"));
          } else if (version == null || !Objects.equals(target.getVersion(), version)) {
            errors.add(new CsvRowError(rowNum, "version", "version mismatch or missing"));
          }
        }
      }

      if (errors.size() > rowErrorsBefore) {
        continue;
      }

      if (target == null) {
        Food food = new Food();
        food.setName(name);
        food.setCategory(category);
        food.setDefaultServingName(servingName);
        food.setDefaultServingGrams(scale1(servingGrams));
        food.setCaloriesPer100g(scale1(kcal));
        food.setProteinPer100g(scale1(protein));
        food.setCarbsPer100g(scale1(carbs));
        food.setFatPer100g(scale1(fat));
        food.setSugarPer100g(scale1(sugar));
        food.setFiberPer100g(scale1(fiber));
        food.setSuitableMealTypes(mealTypes);
        food.setReferencePriceVnd(priceVnd);
        food.setBarcode(barcode);
        food.setFeatureVector(featureVector);
        food.setSource(FoodSource.SYSTEM);
        food.setOwnerUserId(null);
        food.setVerified(true);
        food.setNutritionMode(NutritionMode.MANUAL);
        try {
          nutritionCalculator.applyServingNutrition(food);
        } catch (BusinessException e) {
          errors.add(new CsvRowError(rowNum, "serving_grams", "serving nutrition exceeds column bounds"));
          continue;
        }
        toCreate++;
        pendingSaves.add(food);
      } else {
        if (isFoodUnchanged(
            target, name, category, servingName, servingGrams, kcal, protein, carbs, fat, sugar,
            fiber, mealTypes, priceVnd, barcode, featureVector)) {
          unchanged++;
        } else {
          target.setName(name);
          target.setCategory(category);
          target.setDefaultServingName(servingName);
          target.setDefaultServingGrams(scale1(servingGrams));
          target.setCaloriesPer100g(scale1(kcal));
          target.setProteinPer100g(scale1(protein));
          target.setCarbsPer100g(scale1(carbs));
          target.setFatPer100g(scale1(fat));
          target.setSugarPer100g(scale1(sugar));
          target.setFiberPer100g(scale1(fiber));
          target.setSuitableMealTypes(mealTypes);
          target.setReferencePriceVnd(priceVnd);
          target.setBarcode(barcode);
          target.setFeatureVector(featureVector);
          try {
            nutritionCalculator.applyServingNutrition(target);
          } catch (BusinessException e) {
            errors.add(new CsvRowError(rowNum, "serving_grams", "serving nutrition exceeds column bounds"));
            continue;
          }
          toUpdate++;
          pendingSaves.add(target);
        }
      }
    }

    if (!dryRun && errors.isEmpty() && !pendingSaves.isEmpty()) {
      List<Food> savedFoods = foodRepository.saveAllAndFlush(pendingSaves);
      for (Food saved : savedFoods) {
        if (saved.getBarcode() != null) {
          failureRepository.resolveByBarcode(saved.getBarcode(), saved.getId());
          barcodeMissRepository.deleteById(saved.getBarcode());
        }
      }
    }

    return new CsvImportResult(toCreate, toUpdate, unchanged, errors);
  }

  private CsvImportResult processIngredients(List<CSVRecord> records, boolean dryRun) {
    List<CsvRowError> errors = new ArrayList<>();
    List<Ingredient> existing = ingredientRepository.findByOwnerUserIdIsNullOrderByNameAsc();
    Map<UUID, Ingredient> byId =
        existing.stream().collect(Collectors.toMap(Ingredient::getId, Function.identity()));
    Map<String, UUID> codeOwner = new HashMap<>();
    for (Ingredient i : existing) {
      if (i.getCode() != null) {
        codeOwner.put(i.getCode(), i.getId());
      }
    }
    Set<String> seenCodesInFile = new HashSet<>();
    Set<UUID> seenIdsInFile = new HashSet<>();

    int toCreate = 0;
    int toUpdate = 0;
    int unchanged = 0;
    List<Ingredient> pendingSaves = new ArrayList<>();
    Set<UUID> nutritionChangedIds = new HashSet<>();

    for (CSVRecord record : records) {
      int rowNum = (int) record.getRecordNumber() + 1;
      int rowErrorsBefore = errors.size();

      UUID id = parseOptionalUuid(record.get("id"), rowNum, "id", errors);
      Integer version = parseOptionalInt(record.get("version"), rowNum, "version", errors);
      String code = trimToNull(record.get("code"));
      if (code == null || !FoodValidation.INGREDIENT_CODE_PATTERN.matcher(code).matches()) {
        errors.add(new CsvRowError(rowNum, "code", "must match UPPER_SNAKE format"));
      }
      String name = trimToNull(record.get("name"));
      if (name == null || name.length() > 255) {
        errors.add(new CsvRowError(rowNum, "name", "must be non-blank and <= 255 chars"));
      }
      BigDecimal kcal = parseDecimal(record.get("kcal_100g"), rowNum, "kcal_100g", true, errors);
      BigDecimal protein = parseDecimal(record.get("protein_100g"), rowNum, "protein_100g", true, errors);
      BigDecimal carbs = parseDecimal(record.get("carbs_100g"), rowNum, "carbs_100g", true, errors);
      BigDecimal fat = parseDecimal(record.get("fat_100g"), rowNum, "fat_100g", true, errors);
      BigDecimal sugar = parseOptionalDecimalZero(record.get("sugar_100g"), rowNum, "sugar_100g", errors);
      BigDecimal fiber = parseOptionalDecimalZero(record.get("fiber_100g"), rowNum, "fiber_100g", errors);
      Boolean isAllergen = parseBoolean(record.get("is_allergen"), rowNum, "is_allergen", errors);

      if (kcal != null && protein != null && carbs != null && fat != null && sugar != null && fiber != null) {
        try {
          FoodValidation.validatePer100gIngredientNutrition(kcal, protein, carbs, fat, sugar, fiber);
        } catch (BusinessException e) {
          errors.add(new CsvRowError(rowNum, "kcal_100g", e.getDetails().toString()));
        }
      }

      if (code != null) {
        if (!seenCodesInFile.add(code)) {
          errors.add(new CsvRowError(rowNum, "code", "duplicate code in CSV file"));
        } else {
          UUID existingOwner = codeOwner.get(code);
          if (existingOwner != null && !existingOwner.equals(id)) {
            errors.add(new CsvRowError(rowNum, "code", "code already exists"));
          }
        }
      }

      Ingredient target = null;
      if (id != null) {
        if (!seenIdsInFile.add(id)) {
          errors.add(new CsvRowError(rowNum, "id", "duplicate id in CSV file"));
        } else {
          target = byId.get(id);
          if (target == null) {
            errors.add(new CsvRowError(rowNum, "id", "shared ingredient not found"));
          } else {
            if (version == null || !Objects.equals(target.getVersion(), version)) {
              errors.add(new CsvRowError(rowNum, "version", "version mismatch or missing"));
            }
            if (target.isAllergen() && Boolean.FALSE.equals(isAllergen)) {
              errors.add(
                  new CsvRowError(
                      rowNum,
                      "is_allergen",
                      "cannot unset allergen flag via CSV import"));
            }
          }
        }
      }

      if (errors.size() > rowErrorsBefore) {
        continue;
      }

      if (target == null) {
        Ingredient ing = new Ingredient();
        ing.setCode(code);
        ing.setName(name);
        ing.setCaloriesPer100g(scale1(kcal));
        ing.setProteinPer100g(scale1(protein));
        ing.setCarbsPer100g(scale1(carbs));
        ing.setFatPer100g(scale1(fat));
        ing.setSugarPer100g(scale1(sugar));
        ing.setFiberPer100g(scale1(fiber));
        ing.setAllergen(isAllergen);
        ing.setSource(FoodSource.SYSTEM);
        ing.setOwnerUserId(null);
        ing.setActive(true);
        toCreate++;
        pendingSaves.add(ing);
      } else {
        if (isIngredientUnchanged(target, code, name, kcal, protein, carbs, fat, sugar, fiber, isAllergen)) {
          unchanged++;
        } else {
          boolean macrosChanged =
              decimalDiffers(target.getCaloriesPer100g(), kcal)
                  || decimalDiffers(target.getProteinPer100g(), protein)
                  || decimalDiffers(target.getCarbsPer100g(), carbs)
                  || decimalDiffers(target.getFatPer100g(), fat)
                  || decimalDiffers(target.getSugarPer100g(), sugar)
                  || decimalDiffers(target.getFiberPer100g(), fiber);
          target.setCode(code);
          target.setName(name);
          target.setCaloriesPer100g(scale1(kcal));
          target.setProteinPer100g(scale1(protein));
          target.setCarbsPer100g(scale1(carbs));
          target.setFatPer100g(scale1(fat));
          target.setSugarPer100g(scale1(sugar));
          target.setFiberPer100g(scale1(fiber));
          target.setAllergen(isAllergen);
          toUpdate++;
          pendingSaves.add(target);
          if (macrosChanged) {
            nutritionChangedIds.add(target.getId());
          }
        }
      }
    }

    if (!dryRun && errors.isEmpty() && !pendingSaves.isEmpty()) {
      ingredientRepository.saveAllAndFlush(pendingSaves);
      for (UUID ingId : nutritionChangedIds) {
        adminIngredientService.recalculateAffectedSystemRecipes(ingId);
      }
    }

    return new CsvImportResult(toCreate, toUpdate, unchanged, errors);
  }

  private CsvImportResult processFoodIngredients(List<CSVRecord> records, boolean dryRun) {
    List<CsvRowError> errors = new ArrayList<>();
    Map<UUID, Food> sharedFoodById =
        foodRepository.findByOwnerUserIdIsNullOrderByNameAsc().stream()
            .filter(f -> f.getDeletedAt() == null)
            .collect(Collectors.toMap(Food::getId, Function.identity()));
    Map<String, Ingredient> sharedIngredientByCode =
        ingredientRepository.findByOwnerUserIdIsNullOrderByNameAsc().stream()
            .filter(i -> i.isActive() && i.getCode() != null)
            .collect(Collectors.toMap(Ingredient::getCode, Function.identity()));

    Map<UUID, List<ParsedIngredientLink>> linksByFood = new LinkedHashMap<>();
    Set<String> seenPairs = new HashSet<>();

    for (CSVRecord record : records) {
      int rowNum = (int) record.getRecordNumber() + 1;
      int rowErrorsBefore = errors.size();

      UUID foodId = parseOptionalUuid(record.get("food_id"), rowNum, "food_id", errors);
      if (foodId == null && errors.size() == rowErrorsBefore) {
        errors.add(new CsvRowError(rowNum, "food_id", "must not be blank"));
      }
      Food food = foodId != null ? sharedFoodById.get(foodId) : null;
      if (foodId != null && food == null) {
        errors.add(new CsvRowError(rowNum, "food_id", "active shared food not found"));
      }

      String code = trimToNull(record.get("ingredient_code"));
      if (code == null) {
        errors.add(new CsvRowError(rowNum, "ingredient_code", "must not be blank"));
      }
      Ingredient ingredient = code != null ? sharedIngredientByCode.get(code) : null;
      if (code != null && ingredient == null) {
        errors.add(new CsvRowError(rowNum, "ingredient_code", "active shared ingredient not found"));
      }

      BigDecimal qty = null;
      String rawQty = trimToNull(record.get("quantity_grams"));
      if (rawQty != null) {
        qty = parseDecimal(rawQty, rowNum, "quantity_grams", true, errors);
        if (qty != null && (qty.compareTo(new BigDecimal("0.1")) < 0 || qty.compareTo(new BigDecimal("10000.0")) > 0)) {
          errors.add(new CsvRowError(rowNum, "quantity_grams", "must be between 0.1 and 10000"));
        }
      } else if (food != null && food.getNutritionMode() == NutritionMode.RECIPE) {
        errors.add(new CsvRowError(rowNum, "quantity_grams", "required when food nutrition_mode is RECIPE"));
      }

      if (foodId != null && code != null && !seenPairs.add(foodId + "|" + code)) {
        errors.add(new CsvRowError(rowNum, "ingredient_code", "duplicate food_id + ingredient_code"));
      }

      if (errors.size() > rowErrorsBefore) {
        continue;
      }

      linksByFood
          .computeIfAbsent(foodId, k -> new ArrayList<>())
          .add(new ParsedIngredientLink(ingredient, qty != null ? scale1(qty) : null));
    }

    int toUpdate = 0;
    int unchanged = 0;
    Map<UUID, List<FoodIngredient>> existingByFoodId =
        linksByFood.isEmpty()
            ? Map.of()
            : foodIngredientRepository.findByFoodIdIn(linksByFood.keySet()).stream()
                .collect(Collectors.groupingBy(fi -> fi.getFood().getId()));

    List<Food> foodsToSave = new ArrayList<>();
    for (Map.Entry<UUID, List<ParsedIngredientLink>> entry : linksByFood.entrySet()) {
      Food food = sharedFoodById.get(entry.getKey());
      List<FoodIngredient> existing = existingByFoodId.getOrDefault(entry.getKey(), List.of());
      if (isRecipeUnchanged(existing, entry.getValue())) {
        unchanged++;
      } else {
        toUpdate++;
        if (!dryRun && errors.isEmpty()) {
          Food managedFood =
              foodRepository
                  .findSharedByIdWithIngredients(entry.getKey())
                  .orElseThrow(() -> new BusinessException(ErrorCode.FOOD_NOT_FOUND));
          managedFood.getIngredients().clear();
          foodRepository.saveAndFlush(managedFood);
          List<FoodIngredient> newItems = new ArrayList<>();
          for (ParsedIngredientLink link : entry.getValue()) {
            FoodIngredient fi = new FoodIngredient(managedFood, link.ingredient(), link.qty());
            managedFood.getIngredients().add(fi);
            newItems.add(fi);
          }
          if (managedFood.getNutritionMode() == NutritionMode.RECIPE) {
            nutritionCalculator.recalculateNutritionSnapshot(managedFood, newItems);
          }
          foodsToSave.add(managedFood);
        }
      }
    }

    if (!dryRun && errors.isEmpty() && !foodsToSave.isEmpty()) {
      foodRepository.saveAllAndFlush(foodsToSave);
    }

    return new CsvImportResult(0, toUpdate, unchanged, errors);
  }

  private static byte[] readBytes(MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw new BusinessException(ErrorCode.INVALID_FILE);
    }
    if (file.getSize() > MAX_CSV_BYTES) {
      throw new BusinessException(ErrorCode.PAYLOAD_TOO_LARGE);
    }
    try {
      byte[] bytes = file.getBytes();
      if (bytes.length == 0) {
        throw new BusinessException(ErrorCode.INVALID_FILE);
      }
      if (bytes.length > MAX_CSV_BYTES) {
        throw new BusinessException(ErrorCode.PAYLOAD_TOO_LARGE);
      }
      return bytes;
    } catch (IOException e) {
      throw new BusinessException(ErrorCode.INVALID_FILE);
    }
  }

  private static List<CSVRecord> parseRecords(byte[] bytes, List<String> expectedHeaders) {
    String content = new String(bytes, StandardCharsets.UTF_8);
    if (!content.isEmpty() && content.charAt(0) == '\uFEFF') {
      content = content.substring(1);
    }
    try (CSVParser parser =
        CSVParser.parse(
            new StringReader(content),
            CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build())) {
      Map<String, Integer> headerMap = parser.getHeaderMap();
      if (headerMap == null || !headerMap.keySet().containsAll(expectedHeaders)) {
        throw new BusinessException(
            ErrorCode.CSV_INVALID,
            Map.of("header", "missing required columns: " + expectedHeaders));
      }
      List<CSVRecord> records = parser.getRecords();
      if (records.size() > MAX_CSV_ROWS) {
        throw new BusinessException(
            ErrorCode.CSV_INVALID, Map.of("rows", "must not exceed " + MAX_CSV_ROWS + " rows"));
      }
      return records;
    } catch (IOException | IllegalArgumentException e) {
      throw new BusinessException(
          ErrorCode.CSV_INVALID, Map.of("file", "unable to parse CSV: " + e.getMessage()));
    }
  }

  private static List<String> expectedHeaders(String type) {
    return switch (type) {
      case "foods" -> FOOD_HEADERS;
      case "ingredients" -> INGREDIENT_HEADERS;
      case "food-ingredients" -> FOOD_INGREDIENT_HEADERS;
      default -> throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    };
  }

  private static String trimToNull(String value) {
    if (value == null) return null;
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  private static UUID parseOptionalUuid(
      String raw, int row, String col, List<CsvRowError> errors) {
    String s = trimToNull(raw);
    if (s == null) return null;
    try {
      return UUID.fromString(s);
    } catch (IllegalArgumentException e) {
      errors.add(new CsvRowError(row, col, "invalid UUID"));
      return null;
    }
  }

  private static Integer parseOptionalInt(
      String raw, int row, String col, List<CsvRowError> errors) {
    String s = trimToNull(raw);
    if (s == null) return null;
    try {
      return Integer.parseInt(s);
    } catch (NumberFormatException e) {
      errors.add(new CsvRowError(row, col, "invalid integer"));
      return null;
    }
  }

  private static BigDecimal parseDecimal(
      String raw, int row, String col, boolean required, List<CsvRowError> errors) {
    String s = trimToNull(raw);
    if (s == null) {
      if (required) {
        errors.add(new CsvRowError(row, col, "must not be blank"));
      }
      return null;
    }
    try {
      return new BigDecimal(s);
    } catch (NumberFormatException e) {
      errors.add(new CsvRowError(row, col, "invalid number"));
      return null;
    }
  }

  private static BigDecimal parseOptionalDecimalZero(
      String raw, int row, String col, List<CsvRowError> errors) {
    BigDecimal val = parseDecimal(raw, row, col, false, errors);
    return val != null ? val : BigDecimal.ZERO;
  }

  private static Boolean parseBoolean(
      String raw, int row, String col, List<CsvRowError> errors) {
    String s = trimToNull(raw);
    if (s == null) {
      errors.add(new CsvRowError(row, col, "must be true or false"));
      return null;
    }
    String lower = s.toLowerCase(Locale.ROOT);
    if ("true".equals(lower)) return Boolean.TRUE;
    if ("false".equals(lower)) return Boolean.FALSE;
    errors.add(new CsvRowError(row, col, "must be true or false"));
    return null;
  }

  private static <E extends Enum<E>> E parseEnum(
      Class<E> enumType, String raw, int row, String col, List<CsvRowError> errors) {
    String s = trimToNull(raw);
    if (s == null) {
      errors.add(new CsvRowError(row, col, "must not be blank"));
      return null;
    }
    try {
      return Enum.valueOf(enumType, s);
    } catch (IllegalArgumentException e) {
      errors.add(new CsvRowError(row, col, "invalid enum value: " + s));
      return null;
    }
  }

  private static List<String> parsePipeMealTypes(
      String raw, int row, List<CsvRowError> errors) {
    String s = trimToNull(raw);
    if (s == null) {
      errors.add(new CsvRowError(row, "meal_types", "must contain at least 1 meal type"));
      return List.of();
    }
    List<String> parts = Arrays.stream(s.split("\\|")).map(String::trim).toList();
    try {
      return FoodValidation.validateAndNormalizeMealTypes(parts);
    } catch (BusinessException e) {
      errors.add(new CsvRowError(row, "meal_types", "invalid meal type in list"));
      return List.of();
    }
  }

  private static List<Double> parsePipeFeatureVector(
      String raw, int row, List<CsvRowError> errors) {
    String s = trimToNull(raw);
    if (s == null) {
      return FoodValidation.validateAndNormalizeFeatureVector(null);
    }
    String[] parts = s.split("\\|", -1);
    if (parts.length != 12) {
      errors.add(new CsvRowError(row, "feature_vector", "must have 12 pipe-separated numbers"));
      return List.of();
    }
    List<Double> values = new ArrayList<>(12);
    for (String part : parts) {
      try {
        values.add(Double.parseDouble(part.trim()));
      } catch (NumberFormatException e) {
        errors.add(new CsvRowError(row, "feature_vector", "invalid number in vector"));
        return List.of();
      }
    }
    try {
      return FoodValidation.validateAndNormalizeFeatureVector(values);
    } catch (BusinessException e) {
      errors.add(new CsvRowError(row, "feature_vector", "values must be in [0, 1]"));
      return List.of();
    }
  }

  private static BigDecimal scale1(BigDecimal value) {
    return value.setScale(1, RoundingMode.HALF_UP);
  }

  private static boolean decimalDiffers(BigDecimal a, BigDecimal b) {
    if (a == null && b == null) return false;
    if (a == null || b == null) return true;
    return a.compareTo(b) != 0;
  }

  private static boolean isFoodUnchanged(
      Food f,
      String name,
      FoodCategory category,
      String servingName,
      BigDecimal servingGrams,
      BigDecimal kcal,
      BigDecimal protein,
      BigDecimal carbs,
      BigDecimal fat,
      BigDecimal sugar,
      BigDecimal fiber,
      List<String> mealTypes,
      Integer priceVnd,
      String barcode,
      List<Double> featureVector) {
    return Objects.equals(f.getName(), name)
        && f.getCategory() == category
        && Objects.equals(f.getDefaultServingName(), servingName)
        && !decimalDiffers(f.getDefaultServingGrams(), scale1(servingGrams))
        && !decimalDiffers(f.getCaloriesPer100g(), scale1(kcal))
        && !decimalDiffers(f.getProteinPer100g(), scale1(protein))
        && !decimalDiffers(f.getCarbsPer100g(), scale1(carbs))
        && !decimalDiffers(f.getFatPer100g(), scale1(fat))
        && !decimalDiffers(f.getSugarPer100g(), scale1(sugar))
        && !decimalDiffers(f.getFiberPer100g(), scale1(fiber))
        && Objects.equals(f.getSuitableMealTypes(), mealTypes)
        && Objects.equals(f.getReferencePriceVnd(), priceVnd)
        && Objects.equals(f.getBarcode(), barcode)
        && Objects.equals(f.getFeatureVector(), featureVector);
  }

  private static boolean isIngredientUnchanged(
      Ingredient i,
      String code,
      String name,
      BigDecimal kcal,
      BigDecimal protein,
      BigDecimal carbs,
      BigDecimal fat,
      BigDecimal sugar,
      BigDecimal fiber,
      boolean isAllergen) {
    return Objects.equals(i.getCode(), code)
        && Objects.equals(i.getName(), name)
        && !decimalDiffers(i.getCaloriesPer100g(), scale1(kcal))
        && !decimalDiffers(i.getProteinPer100g(), scale1(protein))
        && !decimalDiffers(i.getCarbsPer100g(), scale1(carbs))
        && !decimalDiffers(i.getFatPer100g(), scale1(fat))
        && !decimalDiffers(i.getSugarPer100g(), scale1(sugar))
        && !decimalDiffers(i.getFiberPer100g(), scale1(fiber))
        && i.isAllergen() == isAllergen;
  }

  private static boolean isRecipeUnchanged(
      List<FoodIngredient> existing, List<ParsedIngredientLink> incoming) {
    if (existing.size() != incoming.size()) {
      return false;
    }
    Map<String, BigDecimal> existingMap = new HashMap<>();
    for (FoodIngredient fi : existing) {
      if (fi.getIngredient() == null || fi.getIngredient().getCode() == null) {
        return false;
      }
      existingMap.put(fi.getIngredient().getCode(), fi.getQuantityGrams());
    }
    for (ParsedIngredientLink link : incoming) {
      String code = link.ingredient().getCode();
      if (!existingMap.containsKey(code)) {
        return false;
      }
      if (decimalDiffers(existingMap.get(code), link.qty())) {
        return false;
      }
    }
    return true;
  }

  private static String sha256Hex(byte[] bytes) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }

  private record ParsedIngredientLink(Ingredient ingredient, BigDecimal qty) {}
}
