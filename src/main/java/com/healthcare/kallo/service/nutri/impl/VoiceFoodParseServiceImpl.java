package com.healthcare.kallo.service.nutri.impl;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.config.NutriProperties;
import com.healthcare.kallo.dto.response.nutri.AllergicIngredientWarning;
import com.healthcare.kallo.dto.response.nutri.VoiceFoodParseResponse;
import com.healthcare.kallo.model.food.Food;
import com.healthcare.kallo.model.food.enums.MealType;
import com.healthcare.kallo.repository.food.FoodRepository;
import com.healthcare.kallo.service.nutri.NutriAllergyChecker;
import com.healthcare.kallo.service.nutri.VoiceFoodParseService;
import com.healthcare.kallo.service.nutri.voice.ExtractedVoiceUtterance;
import com.healthcare.kallo.service.nutri.voice.LlmVoiceFoodExtractor;
import com.healthcare.kallo.service.nutri.voice.RuleBasedVietnameseVoiceParser;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class VoiceFoodParseServiceImpl implements VoiceFoodParseService {

  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
  private static final int SEARCH_FETCH_LIMIT = 10;
  private static final int CANDIDATE_LIMIT = 5;
  private static final double MIN_MATCH_CONFIDENCE = 0.55;

  private final LlmVoiceFoodExtractor llmExtractor;
  private final RuleBasedVietnameseVoiceParser ruleParser;
  private final FoodRepository foodRepository;
  private final NutriAllergyChecker allergyChecker;
  private final NutriProperties nutriProperties;
  private final TransactionTemplate readOnlyTx;

  @Autowired
  public VoiceFoodParseServiceImpl(
      LlmVoiceFoodExtractor llmExtractor,
      RuleBasedVietnameseVoiceParser ruleParser,
      FoodRepository foodRepository,
      NutriAllergyChecker allergyChecker,
      NutriProperties nutriProperties,
      PlatformTransactionManager transactionManager) {
    this.llmExtractor = llmExtractor;
    this.ruleParser = ruleParser;
    this.foodRepository = foodRepository;
    this.allergyChecker = allergyChecker;
    this.nutriProperties = nutriProperties;
    if (transactionManager != null) {
      TransactionTemplate template = new TransactionTemplate(transactionManager);
      template.setReadOnly(true);
      this.readOnlyTx = template;
    } else {
      this.readOnlyTx = null;
    }
  }

  @Override
  public VoiceFoodParseResponse parseTranscript(
      UUID userId, String transcript, MealType defaultMealType) {
    if (transcript == null || transcript.isBlank()) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR);
    }
    String cleanTranscript = transcript.trim();
    int maxItems = nutriProperties.getVoice().getMaxItems();

    Optional<ExtractedVoiceUtterance> llmResult = llmExtractor.extract(cleanTranscript, maxItems);
    ExtractedVoiceUtterance utterance;
    String parserMode;

    if (llmResult.isPresent()) {
      utterance = llmResult.get();
      parserMode = "LLM";
    } else {
      utterance = ruleParser.parse(cleanTranscript, maxItems);
      parserMode = "RULE_BASED";
    }

    MealType resolvedMeal =
        utterance.inferredMealType() != null
            ? utterance.inferredMealType()
            : (defaultMealType != null
                ? defaultMealType
                : RuleBasedVietnameseVoiceParser.inferMealType(cleanTranscript));

    List<VoiceFoodParseResponse.ParsedVoiceFoodItem> mapped =
        readOnlyTx != null
            ? readOnlyTx.execute(status -> resolveItems(userId, utterance.items()))
            : resolveItems(userId, utterance.items());

    return new VoiceFoodParseResponse(
        cleanTranscript,
        resolvedMeal,
        parserMode,
        mapped != null ? mapped : Collections.emptyList());
  }

  private List<VoiceFoodParseResponse.ParsedVoiceFoodItem> resolveItems(
      UUID userId, List<ExtractedVoiceUtterance.ExtractedVoiceFood> extractedItems) {
    if (extractedItems == null || extractedItems.isEmpty()) {
      return Collections.emptyList();
    }

    Set<UUID> allergicIds = allergyChecker.loadUserAllergicIngredientIds(userId);
    List<VoiceFoodParseResponse.ParsedVoiceFoodItem> results =
        new ArrayList<>(extractedItems.size());

    for (ExtractedVoiceUtterance.ExtractedVoiceFood item : extractedItems) {
      List<ScoredFood> matches = searchAndRankCandidates(userId, item.foodQuery());
      results.add(buildParsedItem(item, matches, allergicIds));
    }

    return results;
  }

  private record ScoredFood(Food food, double score) {}

  private List<ScoredFood> searchAndRankCandidates(UUID userId, String query) {
    if (query == null || query.isBlank()) {
      return Collections.emptyList();
    }
    String cleanQuery = query.trim();
    List<Food> rawMatches = new ArrayList<>();

    Page<Food> direct =
        foodRepository.searchFoods(userId, cleanQuery, null, PageRequest.of(0, SEARCH_FETCH_LIMIT));
    if (direct != null && !direct.isEmpty()) {
      rawMatches.addAll(direct.getContent());
    }

    // Fallback: shorten multi-word phrases (3+ words) and still score strictly against the original query
    if (rawMatches.isEmpty()) {
      String[] tokens = cleanQuery.split("\\s+");
      for (int len = tokens.length - 1; len >= 2; len--) {
        String shortened = String.join(" ", java.util.Arrays.copyOf(tokens, len));
        Page<Food> retry =
            foodRepository.searchFoods(
                userId, shortened, null, PageRequest.of(0, SEARCH_FETCH_LIMIT));
        if (retry != null && !retry.isEmpty()) {
          rawMatches.addAll(retry.getContent());
          break;
        }
      }
    }

    return rawMatches.stream()
        .map(food -> new ScoredFood(food, scoreFoodRelevance(cleanQuery, food)))
        .filter(scored -> scored.score() >= MIN_MATCH_CONFIDENCE)
        .sorted(java.util.Comparator.comparingDouble(ScoredFood::score).reversed())
        .limit(CANDIDATE_LIMIT)
        .toList();
  }

  private VoiceFoodParseResponse.ParsedVoiceFoodItem buildParsedItem(
      ExtractedVoiceUtterance.ExtractedVoiceFood item,
      List<ScoredFood> matches,
      Set<UUID> allergicIds) {
    List<VoiceFoodParseResponse.VoiceFoodCandidate> candidates =
        matches.stream().map(scored -> toCandidate(scored.food(), allergicIds)).toList();

    ScoredFood bestScored = matches.isEmpty() ? null : matches.getFirst();
    Food best = bestScored != null ? bestScored.food() : null;
    BigDecimal estimatedGrams = estimateGrams(item, best);
    double confidence =
        bestScored != null
            ? Math.round(bestScored.score() * 100.0) / 100.0
            : 0.0;

    if (best == null) {
      return new VoiceFoodParseResponse.ParsedVoiceFoodItem(
          item.rawPhrase(),
          item.foodQuery(),
          item.quantity(),
          item.unit(),
          estimatedGrams,
          0.0,
          false,
          null,
          item.foodQuery(),
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          false,
          Collections.emptyList(),
          Collections.emptyList());
    }

    List<AllergicIngredientWarning> warnings = allergyChecker.checkFoodAllergies(best, allergicIds);
    BigDecimal factor = estimatedGrams.divide(HUNDRED, 4, RoundingMode.HALF_UP);

    Integer estimatedCalories =
        best.getCaloriesPer100g() != null
            ? best.getCaloriesPer100g().multiply(factor).setScale(0, RoundingMode.HALF_UP).intValue()
            : best.getCaloriesPerServing();
    BigDecimal estimatedProtein = scaleMacro(best.getProteinPer100g(), factor);
    BigDecimal estimatedCarbs = scaleMacro(best.getCarbsPer100g(), factor);
    BigDecimal estimatedFat = scaleMacro(best.getFatPer100g(), factor);

    return new VoiceFoodParseResponse.ParsedVoiceFoodItem(
        item.rawPhrase(),
        item.foodQuery(),
        item.quantity(),
        item.unit(),
        estimatedGrams,
        confidence,
        true,
        best.getId(),
        best.getName(),
        best.getDefaultServingName(),
        best.getDefaultServingGrams(),
        best.getCaloriesPer100g(),
        best.getProteinPer100g(),
        best.getCarbsPer100g(),
        best.getFatPer100g(),
        estimatedCalories,
        estimatedProtein,
        estimatedCarbs,
        estimatedFat,
        !warnings.isEmpty(),
        warnings,
        candidates);
  }

  private VoiceFoodParseResponse.VoiceFoodCandidate toCandidate(Food food, Set<UUID> allergicIds) {
    List<AllergicIngredientWarning> warnings = allergyChecker.checkFoodAllergies(food, allergicIds);
    return new VoiceFoodParseResponse.VoiceFoodCandidate(
        food.getId(),
        food.getName(),
        food.getDefaultServingName(),
        food.getDefaultServingGrams(),
        food.getCaloriesPer100g(),
        food.getProteinPer100g(),
        food.getCarbsPer100g(),
        food.getFatPer100g(),
        !warnings.isEmpty(),
        warnings);
  }

  private BigDecimal estimateGrams(ExtractedVoiceUtterance.ExtractedVoiceFood item, Food food) {
    if (item.explicitGrams() != null && item.explicitGrams().compareTo(BigDecimal.ZERO) > 0) {
      return item.explicitGrams().setScale(1, RoundingMode.HALF_UP);
    }
    BigDecimal qty =
        (item.quantity() != null && item.quantity().compareTo(BigDecimal.ZERO) > 0)
            ? item.quantity()
            : BigDecimal.ONE;
    if (food != null
        && food.getDefaultServingGrams() != null
        && food.getDefaultServingGrams().compareTo(BigDecimal.ZERO) > 0) {
      if (item.unit() == null || item.unit().isBlank()) {
        return food.getDefaultServingGrams().multiply(qty).setScale(1, RoundingMode.HALF_UP);
      }
      String normUnit = RuleBasedVietnameseVoiceParser.normalizeAscii(item.unit());
      String normDefault =
          food.getDefaultServingName() != null
              ? RuleBasedVietnameseVoiceParser.normalizeAscii(food.getDefaultServingName())
              : "";
      if (normDefault.contains(normUnit)
          || normUnit.equals("phan")
          || normUnit.equals("suat")
          || normUnit.equals("bat")
          || normUnit.equals("to")
          || normUnit.equals("dia")
          || normUnit.equals("chen")
          || normUnit.equals("cai")
          || normUnit.equals("o")
          || normUnit.equals("ly")
          || normUnit.equals("coc")) {
        return food.getDefaultServingGrams().multiply(qty).setScale(1, RoundingMode.HALF_UP);
      }
    }
    return RuleBasedVietnameseVoiceParser.fallbackGramsForUnit(item.unit(), qty);
  }

  static double scoreFoodRelevance(String query, Food candidate) {
    if (candidate == null || query == null || query.isBlank() || candidate.getName() == null) {
      return 0.0;
    }
    String qAccented = query.trim().toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", " ");
    String nAccented = candidate.getName().trim().toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", " ");
    if (qAccented.equals(nAccented)) {
      return 0.99;
    }

    String qAscii = RuleBasedVietnameseVoiceParser.normalizeAscii(qAccented);
    String nAscii =
        RuleBasedVietnameseVoiceParser.normalizeAscii(
            candidate.getNameUnaccented() != null ? candidate.getNameUnaccented() : nAccented);
    boolean queryHasDiacritics = !qAccented.equals(qAscii);

    if (qAscii.equals(nAscii)) {
      // If user typed without accents ("pho bo"), full credit; if accents conflict ("chào" vs "cháo"), penalize
      return queryHasDiacritics ? 0.50 : 0.94;
    }

    String[] qTokens = qAccented.split("\\s+");
    String[] nTokens = nAccented.split("\\s+");
    String[] qAsciiTokens = qAscii.split("\\s+");
    String[] nAsciiTokens = nAscii.split("\\s+");

    if (qTokens.length == 0 || nTokens.length == 0) {
      return 0.0;
    }

    double queryScoreSum = 0.0;
    int matchedNameTokens = 0;
    boolean[] usedNameToken = new boolean[nTokens.length];

    for (int i = 0; i < qTokens.length; i++) {
      String qt = qTokens[i];
      String qtAscii = i < qAsciiTokens.length ? qAsciiTokens[i] : RuleBasedVietnameseVoiceParser.normalizeAscii(qt);
      boolean tokenHasAccent = !qt.equals(qtAscii);

      double bestTokenScore = 0.0;
      int bestIdx = -1;

      for (int j = 0; j < nTokens.length; j++) {
        String nt = nTokens[j];
        String ntAscii = j < nAsciiTokens.length ? nAsciiTokens[j] : RuleBasedVietnameseVoiceParser.normalizeAscii(nt);
        double tokenScore = 0.0;

        if (qt.equals(nt)) {
          tokenScore = 1.0;
        } else if (qtAscii.equals(ntAscii)) {
          // Unaccented query token ("pho") matches accented DB token ("phở") well;
          // conflicting accented tokens ("chào" vs "chảo" / "bò" vs "bơ") get heavy penalty
          boolean nameTokenHasAccent = !nt.equals(ntAscii);
          tokenScore = (tokenHasAccent && nameTokenHasAccent) ? 0.15 : 0.85;
        } else if (qt.length() >= 3 && (nt.startsWith(qt) || qt.startsWith(nt))) {
          tokenScore = 0.72;
        }

        if (tokenScore > bestTokenScore) {
          bestTokenScore = tokenScore;
          bestIdx = j;
        }
      }

      queryScoreSum += bestTokenScore;
      if (bestIdx >= 0 && bestTokenScore >= 0.70 && !usedNameToken[bestIdx]) {
        usedNameToken[bestIdx] = true;
        matchedNameTokens++;
      }
    }

    double queryCoverage = queryScoreSum / qTokens.length;
    double nameCoverage = (double) matchedNameTokens / nTokens.length;
    double combined = (0.75 * queryCoverage) + (0.25 * nameCoverage);

    // Bonus for contiguous accented phrase containment (e.g. "cơm trắng" in "cơm trắng dẻo")
    if (nAccented.contains(qAccented) && qAccented.length() >= 4) {
      combined = Math.max(combined, 0.88);
    } else if (!queryHasDiacritics && nAscii.contains(qAscii) && qAscii.length() >= 4) {
      combined = Math.max(combined, 0.84);
    }

    return Math.min(0.98, combined);
  }

  private static BigDecimal scaleMacro(BigDecimal per100g, BigDecimal factor) {
    if (per100g == null) {
      return BigDecimal.ZERO;
    }
    return per100g.multiply(factor).setScale(1, RoundingMode.HALF_UP);
  }
}
