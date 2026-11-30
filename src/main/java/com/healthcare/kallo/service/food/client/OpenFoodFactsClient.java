package com.healthcare.kallo.service.food.client;

import com.healthcare.kallo.service.food.FoodImageStorageService;
import com.healthcare.kallo.service.food.FoodValidation;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class OpenFoodFactsClient {

  private static final Logger log = LoggerFactory.getLogger(OpenFoodFactsClient.class);

  private static final BigDecimal MAX_CALORIES_COLUMN = new BigDecimal("99999.9");
  private static final BigDecimal MAX_MACRO_COLUMN = FoodValidation.MAX_NUMERIC_5_1;
  private static final BigDecimal HUNDRED = new BigDecimal("100");

  private final RestClient restClient;
  private final ObjectMapper objectMapper;

  public OpenFoodFactsClient(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(Duration.ofMillis(2000));
    requestFactory.setReadTimeout(Duration.ofMillis(2500));

    this.restClient = RestClient.builder()
        .baseUrl("https://world.openfoodfacts.org")
        .requestFactory(requestFactory)
        .defaultHeader("User-Agent", "KalloApp - Android/iOS - Version 1.0")
        .build();
  }

  public record OffProductDto(
      String barcode,
      String name,
      BigDecimal caloriesPer100g,
      BigDecimal proteinPer100g,
      BigDecimal carbsPer100g,
      BigDecimal fatPer100g,
      BigDecimal sugarPer100g,
      BigDecimal fiberPer100g,
      String defaultServingName,
      BigDecimal defaultServingGrams,
      String imageUrl
  ) {}

  public sealed interface FetchResult permits FetchResult.Found, FetchResult.NotFound, FetchResult.Unavailable {
    record Found(OffProductDto product) implements FetchResult {}
    record NotFound() implements FetchResult {}
    record Unavailable() implements FetchResult {}
  }

  public FetchResult fetchProduct(String barcode) {
    try {
      String responseBody = restClient.get()
          .uri("/api/v2/product/{barcode}.json", barcode)
          .retrieve()
          .body(String.class);

      if (responseBody == null || responseBody.isBlank()) {
        return new FetchResult.NotFound();
      }

      JsonNode root = objectMapper.readTree(responseBody);
      int status = root.path("status").asInt(0);
      if (status != 1 || !root.hasNonNull("product")) {
        return new FetchResult.NotFound();
      }

      JsonNode product = root.path("product");
      String rawName = firstNonBlankText(product, "product_name", "product_name_vi");
      if (rawName == null) {
        log.info("Rejecting Open Food Facts product {} due to missing product name", barcode);
        return new FetchResult.NotFound();
      }
      String name = truncate(rawName, 255);

      JsonNode nutriments = product.path("nutriments");
      BigDecimal cal = parseRequiredNutrient(nutriments.get("energy-kcal_100g"), MAX_CALORIES_COLUMN);
      if (cal == null) {
        log.info("Rejecting Open Food Facts product {} due to missing or invalid kcal", barcode);
        return new FetchResult.NotFound();
      }
      BigDecimal pro = parseOptionalNutrient(nutriments.get("proteins_100g"), MAX_MACRO_COLUMN);
      BigDecimal carb = parseOptionalNutrient(nutriments.get("carbohydrates_100g"), MAX_MACRO_COLUMN);
      BigDecimal fat = parseOptionalNutrient(nutriments.get("fat_100g"), MAX_MACRO_COLUMN);
      BigDecimal sugar = parseOptionalNutrient(nutriments.get("sugars_100g"), MAX_MACRO_COLUMN);
      BigDecimal fiber = parseOptionalNutrient(nutriments.get("fiber_100g"), MAX_MACRO_COLUMN);
      if (pro == null || carb == null || fat == null || sugar == null || fiber == null) {
        log.info("Rejecting Open Food Facts product {} due to out-of-range nutrients", barcode);
        return new FetchResult.NotFound();
      }

      String rawServingName = firstNonBlankText(product, "serving_size");
      String servingName = truncate(rawServingName != null ? rawServingName : "1 phần (100g)", 100);
      BigDecimal servingGrams = parseServingGrams(product.get("serving_quantity"));
      if (servingGrams == null || !fitsServingBounds(cal, pro, carb, fat, sugar, fiber, servingGrams)) {
        log.info("Rejecting Open Food Facts product {} due to out-of-range serving nutrition", barcode);
        return new FetchResult.NotFound();
      }

      String imageUrl = sanitizeImageUrl(firstNonBlankText(product, "image_front_url"));

      return new FetchResult.Found(
          new OffProductDto(
              barcode,
              name,
              cal,
              pro,
              carb,
              fat,
              sugar,
              fiber,
              servingName,
              servingGrams,
              imageUrl));
    } catch (HttpClientErrorException e) {
      if (e.getStatusCode() == HttpStatus.TOO_MANY_REQUESTS) {
        log.warn("Open Food Facts rate-limited request for barcode {}", barcode);
        return new FetchResult.Unavailable();
      }
      if (e.getStatusCode() == HttpStatus.NOT_FOUND) {
        return new FetchResult.NotFound();
      }
      log.warn("Open Food Facts client error {} for barcode {}: {}", e.getStatusCode(), barcode, e.getMessage());
      return new FetchResult.NotFound();
    } catch (HttpServerErrorException | ResourceAccessException e) {
      log.warn("Open Food Facts unavailable for barcode {}: {}", barcode, e.getMessage());
      return new FetchResult.Unavailable();
    } catch (Exception e) {
      log.warn("Failed parsing Open Food Facts response for barcode {}: {}", barcode, e.getMessage());
      return new FetchResult.Unavailable();
    }
  }

  private static String firstNonBlankText(JsonNode node, String... fields) {
    for (String field : fields) {
      JsonNode valueNode = node.get(field);
      if (valueNode != null && !valueNode.isNull() && valueNode.isString()) {
        String text = valueNode.asString().trim();
        if (!text.isEmpty()) {
          return text;
        }
      }
    }
    return null;
  }

  private static BigDecimal parseRequiredNutrient(JsonNode node, BigDecimal max) {
    if (node == null || node.isNull() || !node.isNumber()) {
      return null;
    }
    double val = node.asDouble();
    if (!Double.isFinite(val) || val < 0.0) {
      return null;
    }
    BigDecimal scaled = BigDecimal.valueOf(val).setScale(1, RoundingMode.HALF_UP);
    return scaled.compareTo(max) <= 0 ? scaled : null;
  }

  private static BigDecimal parseOptionalNutrient(JsonNode node, BigDecimal max) {
    if (node == null || node.isNull()) {
      return BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
    }
    if (!node.isNumber()) {
      return null;
    }
    double val = node.asDouble();
    if (!Double.isFinite(val) || val < 0.0) {
      return null;
    }
    BigDecimal scaled = BigDecimal.valueOf(val).setScale(1, RoundingMode.HALF_UP);
    return scaled.compareTo(max) <= 0 ? scaled : null;
  }

  private static BigDecimal parseServingGrams(JsonNode node) {
    if (node == null || node.isNull()) {
      return new BigDecimal("100.0");
    }
    if (!node.isNumber()) {
      return new BigDecimal("100.0");
    }
    double val = node.asDouble();
    if (!Double.isFinite(val) || val <= 0.0) {
      return new BigDecimal("100.0");
    }
    BigDecimal scaled = BigDecimal.valueOf(val).setScale(1, RoundingMode.HALF_UP);
    if (scaled.compareTo(BigDecimal.ZERO) <= 0 || scaled.compareTo(MAX_CALORIES_COLUMN) > 0) {
      return null;
    }
    return scaled;
  }

  private static boolean fitsServingBounds(
      BigDecimal cal,
      BigDecimal pro,
      BigDecimal carb,
      BigDecimal fat,
      BigDecimal sugar,
      BigDecimal fiber,
      BigDecimal servingGrams) {
    BigDecimal factor = servingGrams.divide(HUNDRED, 4, RoundingMode.HALF_UP);
    try {
      cal.multiply(factor).setScale(0, RoundingMode.HALF_UP).intValueExact();
    } catch (ArithmeticException e) {
      return false;
    }
    return pro.multiply(factor).setScale(1, RoundingMode.HALF_UP).compareTo(MAX_MACRO_COLUMN) <= 0
        && carb.multiply(factor).setScale(1, RoundingMode.HALF_UP).compareTo(MAX_MACRO_COLUMN) <= 0
        && fat.multiply(factor).setScale(1, RoundingMode.HALF_UP).compareTo(MAX_MACRO_COLUMN) <= 0
        && sugar.multiply(factor).setScale(1, RoundingMode.HALF_UP).compareTo(MAX_MACRO_COLUMN) <= 0
        && fiber.multiply(factor).setScale(1, RoundingMode.HALF_UP).compareTo(MAX_MACRO_COLUMN) <= 0;
  }

  private static String sanitizeImageUrl(String rawUrl) {
    if (rawUrl == null || rawUrl.isBlank()) {
      return null;
    }
    try {
      return FoodImageStorageService.normalizeExternalImageUrl(rawUrl);
    } catch (RuntimeException e) {
      return null;
    }
  }

  private static String truncate(String value, int maxLength) {
    return value.length() <= maxLength ? value : value.substring(0, maxLength);
  }
}
