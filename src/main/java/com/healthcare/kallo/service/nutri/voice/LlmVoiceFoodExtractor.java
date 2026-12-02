package com.healthcare.kallo.service.nutri.voice;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.healthcare.kallo.config.ChatProperties;
import com.healthcare.kallo.config.NutriProperties;
import com.healthcare.kallo.model.food.enums.MealType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class LlmVoiceFoodExtractor {

  private static final Logger log = LoggerFactory.getLogger(LlmVoiceFoodExtractor.class);
  private static final Pattern THINK_BLOCK = Pattern.compile("(?is)<think>.*?</think>");
  private static final Pattern JSON_FENCE = Pattern.compile("(?is)```(?:json)?\\s*(.*?)\\s*```");

  private static final String SYSTEM_PROMPT =
      """
      Bạn là bộ trích xuất món ăn từ câu nói tiếng Việt cho ứng dụng theo dõi dinh dưỡng Kallo.
      Chỉ trả về DUY NHẤT một JSON object hợp lệ (không markdown, không giải thích) theo schema:
      {"mealType":"BREAKFAST|LUNCH|DINNER|SNACK|null","items":[{"rawPhrase":"...","foodQuery":"tên món ngắn gọn bằng tiếng Việt có dấu","quantity":1,"unit":"chén|bát|tô|đĩa|cái|ly|g|ml|null","explicitGrams":null}]}
      Quy tắc:
      - Tách riêng từng món khi người dùng nhắc nhiều món.
      - Nếu có khối lượng/thể tích rõ (g, gam, kg, lạng, ml, lít) thì quy đổi ra số gram/ml vào explicitGrams (1 lạng = 100, 1 kg = 1000).
      - Nếu chỉ có đơn vị khẩu phần (chén, tô, cái, ly, đĩa...) thì giữ quantity và unit, để explicitGrams = null.
      - foodQuery chỉ chứa tên món cốt lõi (ví dụ "phở bò", "cơm trắng", "thịt bò xào rau", "cá hồi") để tìm trong từ điển món ăn.
      - Nếu câu không nhắc món ăn/đồ uống nào, trả về {"mealType":null,"items":[]}.
      """;

  private final ObjectProvider<ChatProperties> chatPropertiesProvider;
  private final NutriProperties nutriProperties;
  private final ObjectMapper objectMapper;
  private final RestClient overrideClient;

  @Autowired
  public LlmVoiceFoodExtractor(
      ObjectProvider<ChatProperties> chatPropertiesProvider,
      NutriProperties nutriProperties,
      ObjectMapper objectMapper) {
    this(chatPropertiesProvider, nutriProperties, objectMapper, null);
  }

  LlmVoiceFoodExtractor(
      ObjectProvider<ChatProperties> chatPropertiesProvider,
      NutriProperties nutriProperties,
      ObjectMapper objectMapper,
      RestClient overrideClient) {
    this.chatPropertiesProvider = chatPropertiesProvider;
    this.nutriProperties = nutriProperties;
    this.objectMapper = objectMapper;
    this.overrideClient = overrideClient;
  }

  public Optional<ExtractedVoiceUtterance> extract(String transcript, int maxItems) {
    if (!nutriProperties.getVoice().isLlmEnabled()) {
      return Optional.empty();
    }
    ChatProperties chatProperties = chatPropertiesProvider.getIfAvailable();
    if (chatProperties == null || !chatProperties.enabled() || chatProperties.llm() == null) {
      return Optional.empty();
    }
    String baseUrl = chatProperties.llm().baseUrl();
    if (baseUrl == null || baseUrl.isBlank()) {
      return Optional.empty();
    }

    try {
      RestClient client =
          overrideClient != null
              ? overrideClient
              : buildClient(
                  baseUrl,
                  nutriProperties.getVoice().getLlmConnectTimeout(),
                  nutriProperties.getVoice().getLlmReadTimeout());

      LlmRequest payload =
          new LlmRequest(
              chatProperties.llm().model(),
              List.of(
                  new LlmMessage("system", SYSTEM_PROMPT),
                  new LlmMessage("user", transcript)),
              0.1,
              360,
              false);

      String responseBody =
          client
              .post()
              .uri(resolveCompletionsPath(baseUrl))
              .headers(headers -> applyHeaders(headers, chatProperties.llm().apiKey()))
              .contentType(MediaType.APPLICATION_JSON)
              .body(payload)
              .retrieve()
              .body(String.class);

      return parseLlmResponse(responseBody, maxItems);
    } catch (Exception ex) {
      log.debug("LLM voice food extraction failed, falling back to rule-based parser: {}", ex.getMessage());
      return Optional.empty();
    }
  }

  Optional<ExtractedVoiceUtterance> parseLlmResponse(String responseBody, int maxItems) {
    if (responseBody == null || responseBody.isBlank()) {
      return Optional.empty();
    }
    try {
      JsonNode root = objectMapper.readTree(responseBody);
      JsonNode choices = root.path("choices");
      if (!choices.isArray() || choices.isEmpty()) {
        return Optional.empty();
      }
      String rawContent = choices.get(0).path("message").path("content").asString("");
      if (rawContent.isBlank()) {
        return Optional.empty();
      }

      String jsonCandidate = extractJsonObject(rawContent);
      if (jsonCandidate == null) {
        return Optional.empty();
      }

      JsonNode parsed = objectMapper.readTree(jsonCandidate);
      if (!parsed.isObject() || !parsed.has("items") || !parsed.path("items").isArray()) {
        return Optional.empty();
      }

      MealType inferredMeal = parseMealType(parsed.path("mealType").asString(""));
      List<ExtractedVoiceUtterance.ExtractedVoiceFood> items = new ArrayList<>();
      for (JsonNode node : parsed.path("items")) {
        if (items.size() >= maxItems) {
          break;
        }
        String foodQuery = node.path("foodQuery").asString("").trim();
        if (foodQuery.isBlank()) {
          continue;
        }
        String rawPhrase = node.path("rawPhrase").asString(foodQuery).trim();
        BigDecimal quantity = positiveDecimalOrNull(node.path("quantity"));
        if (quantity == null) {
          quantity = BigDecimal.ONE;
        }
        String unit = blankToNull(node.path("unit").asString(""));
        BigDecimal explicitGrams = positiveDecimalOrNull(node.path("explicitGrams"));
        if (explicitGrams != null) {
          explicitGrams = explicitGrams.setScale(1, RoundingMode.HALF_UP);
        }
        items.add(
            new ExtractedVoiceUtterance.ExtractedVoiceFood(
                rawPhrase, foodQuery, quantity, unit, explicitGrams));
      }

      return Optional.of(new ExtractedVoiceUtterance(inferredMeal, items));
    } catch (Exception ex) {
      log.debug("Failed to parse LLM voice JSON payload: {}", ex.getMessage());
      return Optional.empty();
    }
  }

  private static String extractJsonObject(String content) {
    String withoutThink = THINK_BLOCK.matcher(content).replaceAll("").trim();
    var fenceMatcher = JSON_FENCE.matcher(withoutThink);
    if (fenceMatcher.find()) {
      withoutThink = fenceMatcher.group(1).trim();
    }
    int start = withoutThink.indexOf('{');
    int end = withoutThink.lastIndexOf('}');
    if (start < 0 || end <= start) {
      return null;
    }
    return withoutThink.substring(start, end + 1);
  }

  private static MealType parseMealType(String value) {
    if (value == null || value.isBlank() || "null".equalsIgnoreCase(value.trim())) {
      return null;
    }
    try {
      return MealType.valueOf(value.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static BigDecimal positiveDecimalOrNull(JsonNode node) {
    if (node == null || node.isNull() || node.isMissingNode()) {
      return null;
    }
    try {
      BigDecimal val = node.isNumber() ? node.decimalValue() : new BigDecimal(node.asString("").trim());
      return val.compareTo(BigDecimal.ZERO) > 0 ? val : null;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static String blankToNull(String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() || "null".equalsIgnoreCase(trimmed) ? null : trimmed;
  }

  private static RestClient buildClient(String baseUrl, Duration connectTimeout, Duration readTimeout) {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(connectTimeout);
    factory.setReadTimeout(readTimeout);
    return RestClient.builder()
        .baseUrl(trimTrailingSlash(baseUrl))
        .requestFactory(factory)
        .build();
  }

  private static void applyHeaders(HttpHeaders headers, String apiKey) {
    if (apiKey != null && !apiKey.isBlank()) {
      headers.setBearerAuth(apiKey.trim());
    }
  }

  private static String trimTrailingSlash(String url) {
    String trimmed = url.trim();
    while (trimmed.endsWith("/")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1);
    }
    return trimmed;
  }

  private static String resolveCompletionsPath(String baseUrl) {
    String clean = trimTrailingSlash(baseUrl);
    if (clean.endsWith("/chat/completions")) {
      return "";
    }
    URI uri = URI.create(clean);
    String path = uri.getPath();
    if (path == null || path.isEmpty() || "/".equals(path)) {
      return "/v1/chat/completions";
    }
    return "/chat/completions";
  }

  private record LlmRequest(
      String model,
      List<LlmMessage> messages,
      double temperature,
      @JsonProperty("max_tokens") int maxTokens,
      boolean stream) {}

  private record LlmMessage(String role, String content) {}
}
