package com.healthcare.kallo.service.nutri.voice;

import com.healthcare.kallo.model.food.enums.MealType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class RuleBasedVietnameseVoiceParser {

  private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");
  private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");

  private static final Pattern SPLIT_CONNECTORS =
      Pattern.compile(
          "\\s*(?:,|;|\\+|(?<!\\p{L})(?:và|với|cùng\\s+với|cùng|kèm\\s+theo|kèm|thêm)(?!\\p{L}))\\s*",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

  private static final Pattern LEADING_FILLERS =
      Pattern.compile(
          "^(?:(?:cho\\s+(?:tôi|mình|em)\\s+)?(?:ghi|lưu|thêm|nhập)\\s*(?:giúp|dùm|nhật\\s*ký)?\\s*)?"
              + "(?:(?:hôm\\s+nay|lúc\\s+nãy|mới\\s+nãy|hồi\\s+nãy|vừa\\s+nãy|sáng\\s+nay|trưa\\s+nay|chiều\\s+nay|tối\\s+nay|bữa\\s+sáng|bữa\\s+trưa|bữa\\s+tối|bữa\\s+phụ|bữa\\s+xế|buổi\\s+sáng|buổi\\s+trưa|buổi\\s+chiều|buổi\\s+tối)\\s*)*"
              + "(?:(?:tôi|mình|em|anh|chị)\\s+)?"
              + "(?:(?:có|đã|vừa|mới|vừa\\s+mới|đang)\\s+)*"
              + "(?:(?:ăn\\s+sáng|ăn\\s+trưa|ăn\\s+tối|ăn\\s+vặt|ăn\\s+nhẹ|ăn|uống|dùng|làm)\\s+(?:một\\s+chút\\s+|ít\\s+|thêm\\s+)?)?",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

  private static final Pattern WEIGHT_PATTERN =
      Pattern.compile(
          "(?:(?:khoảng|tầm|chừng|cỡ|gần|hơn)\\s+)?"
              + "(\\d+(?:[.,]\\d+)?|\\d+\\s*/\\s*\\d+)\\s*"
              + "(kg|kí|ký|ki-lô|kilo|lạng|gam|gram|gr|g|lít|lit|ml|l)(?!\\p{L})",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

  private static final Pattern LEADING_SERVING_PATTERN =
      Pattern.compile(
          "^(?:(?:khoảng|tầm|chừng|cỡ)\\s+)?"
              + "(\\d+(?:[.,]\\d+)?|\\d+\\s*/\\s*\\d+)\\s*"
              + "(?:(chén|bát|tô|đĩa|dĩa|phần|suất|ổ|cái|chiếc|miếng|lát|quả|trái|ly|cốc|chai|lon|hộp|hũ|gói|bịch|muỗng|thìa|viên|cuốn|xâu|xiên|nhánh|củ|bông|nắm)(?!\\p{L}))?\\s*"
              + "(?:(rưỡi)(?!\\p{L})\\s+)?",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

  private static final Pattern TRAILING_APPROX =
      Pattern.compile(
          "(?<!\\p{L})(?:khoảng|tầm|chừng|cỡ|nặng|được|hết)\\s*$",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

  private static final Pattern NOISE_PHRASES =
      Pattern.compile(
          "(?<!\\p{L})(?:xin\\s+chào|chào\\s+bạn|chào\\s+em|chào\\s+anh|chào\\s+chị|chào|a\\s*lô|alo|hello|hi|hey|test|testing|thử\\s+mic|thử\\s+micro|thử\\s+giọng|mic|micro|cảm\\s+ơn|cám\\s+ơn|tạm\\s+biệt|ok|okay|oke|ừ|ờ|à|ơ|vâng|dạ|nghe\\s+rõ\\s+không|có\\s+nghe\\s+không)(?!\\p{L})",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

  private static final Pattern HAS_LETTER = Pattern.compile("\\p{L}");

  private static final Map<String, BigDecimal> DEFAULT_UNIT_GRAMS = new LinkedHashMap<>();

  static {
    DEFAULT_UNIT_GRAMS.put("chen", BigDecimal.valueOf(150));
    DEFAULT_UNIT_GRAMS.put("bat", BigDecimal.valueOf(350));
    DEFAULT_UNIT_GRAMS.put("to", BigDecimal.valueOf(450));
    DEFAULT_UNIT_GRAMS.put("dia", BigDecimal.valueOf(300));
    DEFAULT_UNIT_GRAMS.put("phan", BigDecimal.valueOf(250));
    DEFAULT_UNIT_GRAMS.put("suat", BigDecimal.valueOf(300));
    DEFAULT_UNIT_GRAMS.put("o", BigDecimal.valueOf(180));
    DEFAULT_UNIT_GRAMS.put("cai", BigDecimal.valueOf(120));
    DEFAULT_UNIT_GRAMS.put("chiec", BigDecimal.valueOf(120));
    DEFAULT_UNIT_GRAMS.put("mieng", BigDecimal.valueOf(60));
    DEFAULT_UNIT_GRAMS.put("lat", BigDecimal.valueOf(40));
    DEFAULT_UNIT_GRAMS.put("qua", BigDecimal.valueOf(100));
    DEFAULT_UNIT_GRAMS.put("trai", BigDecimal.valueOf(100));
    DEFAULT_UNIT_GRAMS.put("ly", BigDecimal.valueOf(250));
    DEFAULT_UNIT_GRAMS.put("coc", BigDecimal.valueOf(250));
    DEFAULT_UNIT_GRAMS.put("chai", BigDecimal.valueOf(330));
    DEFAULT_UNIT_GRAMS.put("lon", BigDecimal.valueOf(330));
    DEFAULT_UNIT_GRAMS.put("hop", BigDecimal.valueOf(180));
    DEFAULT_UNIT_GRAMS.put("hu", BigDecimal.valueOf(100));
    DEFAULT_UNIT_GRAMS.put("goi", BigDecimal.valueOf(75));
    DEFAULT_UNIT_GRAMS.put("bich", BigDecimal.valueOf(100));
    DEFAULT_UNIT_GRAMS.put("muong", BigDecimal.valueOf(15));
    DEFAULT_UNIT_GRAMS.put("thia", BigDecimal.valueOf(15));
    DEFAULT_UNIT_GRAMS.put("vien", BigDecimal.valueOf(25));
    DEFAULT_UNIT_GRAMS.put("cuon", BigDecimal.valueOf(70));
    DEFAULT_UNIT_GRAMS.put("xau", BigDecimal.valueOf(80));
    DEFAULT_UNIT_GRAMS.put("xien", BigDecimal.valueOf(80));
  }

  public ExtractedVoiceUtterance parse(String rawTranscript, int maxItems) {
    if (rawTranscript == null || rawTranscript.isBlank()) {
      return new ExtractedVoiceUtterance(null, List.of());
    }

    String cleaned = normalizeSpaces(rawTranscript.replaceAll("[“”\"'!?()]+", " "));
    MealType inferredMeal = inferMealType(cleaned);

    if (isPureNoiseUtterance(cleaned)) {
      return new ExtractedVoiceUtterance(inferredMeal, List.of());
    }

    String withoutLead = stripLeadingFillers(cleaned);
    if (withoutLead.isBlank() || isPureNoiseUtterance(withoutLead)) {
      return new ExtractedVoiceUtterance(inferredMeal, List.of());
    }

    String[] rawSegments = SPLIT_CONNECTORS.split(withoutLead);
    List<ExtractedVoiceUtterance.ExtractedVoiceFood> items = new ArrayList<>();

    for (String segment : rawSegments) {
      if (items.size() >= maxItems) {
        break;
      }
      String trimmed = stripLeadingFillers(normalizeSpaces(segment));
      if (trimmed.isBlank() || isPureNoiseUtterance(trimmed)) {
        continue;
      }
      ExtractedVoiceUtterance.ExtractedVoiceFood parsed = parseSegment(trimmed);
      if (parsed != null && !parsed.foodQuery().isBlank() && !isPureNoiseUtterance(parsed.foodQuery())) {
        items.add(parsed);
      }
    }

    return new ExtractedVoiceUtterance(inferredMeal, items);
  }

  public static boolean isPureNoiseUtterance(String text) {
    if (text == null || text.isBlank()) {
      return true;
    }
    String withoutNoise = NOISE_PHRASES.matcher(text).replaceAll(" ");
    String stripped = withoutNoise.replaceAll("[0-9.,;:!?\\-+/]+", " ").trim();
    return stripped.isEmpty() || !HAS_LETTER.matcher(stripped).find();
  }

  public static BigDecimal fallbackGramsForUnit(String unit, BigDecimal quantity) {
    BigDecimal safeQty = (quantity != null && quantity.compareTo(BigDecimal.ZERO) > 0)
        ? quantity
        : BigDecimal.ONE;
    if (unit == null || unit.isBlank()) {
      return safeQty.multiply(BigDecimal.valueOf(100)).setScale(1, RoundingMode.HALF_UP);
    }
    String normalized = normalizeAscii(unit);
    BigDecimal perUnit = DEFAULT_UNIT_GRAMS.getOrDefault(normalized, BigDecimal.valueOf(100));
    return safeQty.multiply(perUnit).setScale(1, RoundingMode.HALF_UP);
  }

  public static MealType inferMealType(String text) {
    String norm = normalizeAscii(text);
    if (containsAny(norm, "bua sang", "an sang", "sang nay", "buoi sang")) {
      return MealType.BREAKFAST;
    }
    if (containsAny(norm, "bua trua", "an trua", "trua nay", "buoi trua")) {
      return MealType.LUNCH;
    }
    if (containsAny(norm, "bua toi", "an toi", "toi nay", "buoi toi", "chieu toi")) {
      return MealType.DINNER;
    }
    if (containsAny(norm, "an vat", "bua phu", "bua xe", "xe chieu", "chieu nay", "chieu vua", "an nhe")) {
      return MealType.SNACK;
    }
    return null;
  }

  private ExtractedVoiceUtterance.ExtractedVoiceFood parseSegment(String rawPhrase) {
    String normalizedNumbers = replaceVietnameseNumbers(rawPhrase);
    BigDecimal explicitGrams = null;
    BigDecimal quantity = null;
    String unit = null;

    // 1. Extract explicit weight/volume (e.g., "200g", "450 gam", "2 lạng", "0.5 kg", "250 ml")
    Matcher weightMatcher = WEIGHT_PATTERN.matcher(normalizedNumbers);
    String working = normalizedNumbers;
    if (weightMatcher.find()) {
      BigDecimal value = parseNumericToken(weightMatcher.group(1));
      String weightUnit = normalizeAscii(weightMatcher.group(2));
      if (value != null && value.compareTo(BigDecimal.ZERO) > 0) {
        explicitGrams = toGrams(value, weightUnit);
        unit = weightMatcher.group(2).toLowerCase(Locale.ROOT);
      }
      working =
          normalizeSpaces(
              normalizedNumbers.substring(0, weightMatcher.start())
                  + " "
                  + normalizedNumbers.substring(weightMatcher.end()));
      working = TRAILING_APPROX.matcher(working).replaceAll("").trim();
    }

    // 2. Extract leading serving count & unit (e.g., "1 chén", "0.5 cái", "1.5 tô")
    Matcher servingMatcher = LEADING_SERVING_PATTERN.matcher(working);
    if (servingMatcher.find() && !servingMatcher.group(0).isBlank()) {
      BigDecimal qty = parseNumericToken(servingMatcher.group(1));
      String matchedUnit = servingMatcher.group(2);
      boolean hasRuoi = servingMatcher.group(3) != null;
      if (qty != null && qty.compareTo(BigDecimal.ZERO) > 0) {
        if (hasRuoi) {
          qty = qty.add(new BigDecimal("0.5"));
        }
        quantity = qty;
        if (matchedUnit != null && !matchedUnit.isBlank()) {
          unit = matchedUnit.toLowerCase(Locale.ROOT);
        }
        String remainder = working.substring(servingMatcher.end()).trim();
        if (!remainder.isBlank()) {
          working = remainder;
        }
      }
    }

    // Clean stray prepositions/trailing punctuation
    String foodQuery =
        working
            .replaceAll("^(?:của|món|là|gồm|với)\\s+", "")
            .replaceAll("[.,;:]+$", "")
            .trim();

    if (foodQuery.isBlank()) {
      foodQuery = rawPhrase.trim();
    }
    if (quantity == null) {
      quantity = BigDecimal.ONE;
    }

    return new ExtractedVoiceUtterance.ExtractedVoiceFood(
        rawPhrase, foodQuery, quantity, unit, explicitGrams);
  }

  private static String stripLeadingFillers(String input) {
    String current = input;
    for (int i = 0; i < 3; i++) {
      String next = LEADING_FILLERS.matcher(current).replaceFirst("").trim();
      if (next.equals(current)) {
        break;
      }
      current = next;
    }
    return current;
  }

  private static String replaceVietnameseNumbers(String input) {
    String out = input;
    out = out.replaceAll("(?iu)(?<!\\p{L})một\\s+trăm\\s+rưỡi(?!\\p{L})", "150");
    out = out.replaceAll("(?iu)(?<!\\p{L})hai\\s+trăm\\s+rưỡi(?!\\p{L})", "250");
    out = out.replaceAll("(?iu)(?<!\\p{L})ba\\s+trăm\\s+rưỡi(?!\\p{L})", "350");
    out = out.replaceAll("(?iu)(?<!\\p{L})bốn\\s+trăm\\s+rưỡi(?!\\p{L})", "450");
    out = out.replaceAll("(?iu)(?<!\\p{L})một\\s+trăm(?!\\p{L})", "100");
    out = out.replaceAll("(?iu)(?<!\\p{L})hai\\s+trăm(?!\\p{L})", "200");
    out = out.replaceAll("(?iu)(?<!\\p{L})ba\\s+trăm(?!\\p{L})", "300");
    out = out.replaceAll("(?iu)(?<!\\p{L})bốn\\s+trăm(?!\\p{L})", "400");
    out = out.replaceAll("(?iu)(?<!\\p{L})năm\\s+trăm(?!\\p{L})", "500");
    out = out.replaceAll("(?iu)(?<!\\p{L})một\\s+nửa(?!\\p{L})", "0.5");
    out = out.replaceAll("(?iu)(?<!\\p{L})nửa(?!\\p{L})", "0.5");
    out = out.replaceAll("(?iu)(?<!\\p{L})một\\s+rưỡi(?!\\p{L})", "1.5");
    out = out.replaceAll("(?iu)(?<!\\p{L})hai\\s+rưỡi(?!\\p{L})", "2.5");
    out = out.replaceAll("(?iu)(?<!\\p{L})một(?!\\p{L})", "1");
    out = out.replaceAll("(?iu)(?<!\\p{L})hai(?!\\p{L})", "2");
    out = out.replaceAll("(?iu)(?<!\\p{L})ba(?!\\p{L})", "3");
    out = out.replaceAll("(?iu)(?<!\\p{L})bốn(?!\\p{L})", "4");
    out = out.replaceAll("(?iu)(?<!\\p{L})năm(?!\\p{L})", "5");
    out = out.replaceAll("(?iu)(?<!\\p{L})sáu(?!\\p{L})", "6");
    out = out.replaceAll("(?iu)(?<!\\p{L})bảy(?!\\p{L})", "7");
    out = out.replaceAll("(?iu)(?<!\\p{L})tám(?!\\p{L})", "8");
    out = out.replaceAll("(?iu)(?<!\\p{L})chín(?!\\p{L})", "9");
    out = out.replaceAll("(?iu)(?<!\\p{L})mười(?!\\p{L})", "10");
    return out;
  }

  private static BigDecimal parseNumericToken(String token) {
    if (token == null || token.isBlank()) {
      return null;
    }
    String clean = token.trim().replace(',', '.');
    try {
      if (clean.contains("/")) {
        String[] parts = clean.split("/");
        if (parts.length == 2) {
          BigDecimal num = new BigDecimal(parts[0].trim());
          BigDecimal den = new BigDecimal(parts[1].trim());
          if (den.compareTo(BigDecimal.ZERO) > 0) {
            return num.divide(den, 2, RoundingMode.HALF_UP);
          }
        }
        return null;
      }
      return new BigDecimal(clean);
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static BigDecimal toGrams(BigDecimal value, String normalizedUnit) {
    BigDecimal multiplier =
        switch (normalizedUnit) {
          case "kg", "ki", "ky", "ki-lo", "kilo", "lit", "l" -> BigDecimal.valueOf(1000);
          case "lang" -> BigDecimal.valueOf(100);
          default -> BigDecimal.ONE;
        };
    return value.multiply(multiplier).setScale(1, RoundingMode.HALF_UP);
  }

  private static boolean containsAny(String haystack, String... needles) {
    for (String needle : needles) {
      if (haystack.contains(needle)) {
        return true;
      }
    }
    return false;
  }

  private static String normalizeSpaces(String text) {
    return MULTI_SPACE.matcher(text.trim()).replaceAll(" ");
  }

  public static String normalizeAscii(String text) {
    if (text == null) {
      return "";
    }
    String decomposed = Normalizer.normalize(text.trim(), Normalizer.Form.NFD);
    String unaccented =
        COMBINING_MARKS
            .matcher(decomposed)
            .replaceAll("")
            .replace('đ', 'd')
            .replace('Đ', 'D');
    return MULTI_SPACE.matcher(unaccented.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
  }
}
