package com.healthcare.kallo.service.admin;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.model.food.Food;
import com.healthcare.kallo.model.food.FoodIngredient;
import com.healthcare.kallo.model.food.Ingredient;
import com.healthcare.kallo.repository.food.FoodIngredientRepository;
import com.healthcare.kallo.repository.food.FoodRepository;
import com.healthcare.kallo.repository.food.IngredientRepository;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CsvExportService {

  private static final byte[] UTF8_BOM = new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

  private final FoodRepository foodRepository;
  private final IngredientRepository ingredientRepository;
  private final FoodIngredientRepository foodIngredientRepository;

  public CsvExportService(
      FoodRepository foodRepository,
      IngredientRepository ingredientRepository,
      FoodIngredientRepository foodIngredientRepository) {
    this.foodRepository = foodRepository;
    this.ingredientRepository = ingredientRepository;
    this.foodIngredientRepository = foodIngredientRepository;
  }

  @Transactional(readOnly = true)
  public byte[] exportCsv(String type) {
    return switch (type) {
      case "foods" -> exportFoods();
      case "ingredients" -> exportIngredients();
      case "food-ingredients" -> exportFoodIngredients();
      default -> throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    };
  }

  private byte[] exportFoods() {
    List<Food> foods =
        foodRepository.findByOwnerUserIdIsNullOrderByNameAsc().stream()
            .filter(f -> f.getDeletedAt() == null)
            .toList();
    String[] headers = {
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
      "feature_vector"
    };
    return writeCsv(
        headers,
        printer -> {
          for (Food f : foods) {
            String mealTypes =
                f.getSuitableMealTypes() == null ? "" : String.join("|", f.getSuitableMealTypes());
            String featureVector =
                f.getFeatureVector() == null
                    ? ""
                    : f.getFeatureVector().stream()
                        .map(String::valueOf)
                        .collect(Collectors.joining("|"));
            printer.printRecord(
                safeCell(f.getId()),
                safeCell(f.getVersion()),
                safeCell(f.getName()),
                safeCell(f.getCategory().name()),
                safeCell(f.getDefaultServingName()),
                safeCell(f.getDefaultServingGrams()),
                safeCell(f.getCaloriesPer100g()),
                safeCell(f.getProteinPer100g()),
                safeCell(f.getCarbsPer100g()),
                safeCell(f.getFatPer100g()),
                safeCell(f.getSugarPer100g()),
                safeCell(f.getFiberPer100g()),
                safeCell(mealTypes),
                safeCell(f.getReferencePriceVnd()),
                safeCell(f.getBarcode()),
                safeCell(featureVector));
          }
        });
  }

  private byte[] exportIngredients() {
    List<Ingredient> ingredients = ingredientRepository.findByOwnerUserIdIsNullOrderByNameAsc();
    String[] headers = {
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
      "is_allergen"
    };
    return writeCsv(
        headers,
        printer -> {
          for (Ingredient i : ingredients) {
            printer.printRecord(
                safeCell(i.getId()),
                safeCell(i.getVersion()),
                safeCell(i.getCode()),
                safeCell(i.getName()),
                safeCell(i.getCaloriesPer100g()),
                safeCell(i.getProteinPer100g()),
                safeCell(i.getCarbsPer100g()),
                safeCell(i.getFatPer100g()),
                safeCell(i.getSugarPer100g()),
                safeCell(i.getFiberPer100g()),
                safeCell(i.isAllergen()));
          }
        });
  }

  private byte[] exportFoodIngredients() {
    List<Food> activeSharedFoods =
        foodRepository.findByOwnerUserIdIsNullOrderByNameAsc().stream()
            .filter(f -> f.getDeletedAt() == null)
            .toList();
    List<UUID> foodIds = activeSharedFoods.stream().map(Food::getId).toList();
    List<FoodIngredient> links =
        foodIds.isEmpty() ? List.of() : foodIngredientRepository.findByFoodIdIn(foodIds);
    links.sort(
        Comparator.comparing((FoodIngredient fi) -> fi.getFood().getId().toString())
            .thenComparing(
                fi -> fi.getIngredient().getCode() != null ? fi.getIngredient().getCode() : ""));

    String[] headers = {"food_id", "ingredient_code", "quantity_grams"};
    return writeCsv(
        headers,
        printer -> {
          for (FoodIngredient fi : links) {
            Ingredient ing = fi.getIngredient();
            if (ing == null || ing.getOwnerUserId() != null || ing.getCode() == null) {
              continue;
            }
            printer.printRecord(
                safeCell(fi.getFood().getId()),
                safeCell(ing.getCode()),
                safeCell(fi.getQuantityGrams()));
          }
        });
  }

  private byte[] writeCsv(String[] headers, CsvBodyWriter writer) {
    try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      out.write(UTF8_BOM);
      try (OutputStreamWriter osw = new OutputStreamWriter(out, StandardCharsets.UTF_8);
          CSVPrinter printer =
              new CSVPrinter(
                  osw, CSVFormat.DEFAULT.builder().setHeader(headers).build())) {
        writer.write(printer);
        printer.flush();
      }
      return out.toByteArray();
    } catch (IOException e) {
      throw new IllegalStateException("Failed to generate CSV export", e);
    }
  }

  /** Neutralizes spreadsheet formula injection by prefixing =, +, -, @ with a single quote. */
  static String safeCell(Object value) {
    if (value == null) {
      return "";
    }
    String str = value.toString();
    if (str.isEmpty()) {
      return "";
    }
    char first = str.charAt(0);
    if (first == '=' || first == '+' || first == '-' || first == '@') {
      return "'" + str;
    }
    return str;
  }

  @FunctionalInterface
  private interface CsvBodyWriter {
    void write(CSVPrinter printer) throws IOException;
  }
}
