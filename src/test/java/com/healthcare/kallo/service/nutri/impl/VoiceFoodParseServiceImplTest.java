package com.healthcare.kallo.service.nutri.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.healthcare.kallo.config.NutriProperties;
import com.healthcare.kallo.dto.response.nutri.AllergicIngredientWarning;
import com.healthcare.kallo.dto.response.nutri.VoiceFoodParseResponse;
import com.healthcare.kallo.model.food.Food;
import com.healthcare.kallo.model.food.enums.MealType;
import com.healthcare.kallo.repository.food.FoodRepository;
import com.healthcare.kallo.service.nutri.NutriAllergyChecker;
import com.healthcare.kallo.service.nutri.voice.ExtractedVoiceUtterance;
import com.healthcare.kallo.service.nutri.voice.LlmVoiceFoodExtractor;
import com.healthcare.kallo.service.nutri.voice.RuleBasedVietnameseVoiceParser;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

class VoiceFoodParseServiceImplTest {

  private LlmVoiceFoodExtractor llmExtractor;
  private RuleBasedVietnameseVoiceParser ruleParser;
  private FoodRepository foodRepository;
  private NutriAllergyChecker allergyChecker;
  private VoiceFoodParseServiceImpl service;

  private final UUID userId = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    llmExtractor = mock(LlmVoiceFoodExtractor.class);
    ruleParser = new RuleBasedVietnameseVoiceParser();
    foodRepository = mock(FoodRepository.class);
    allergyChecker = mock(NutriAllergyChecker.class);
    NutriProperties props = new NutriProperties();
    service =
        new VoiceFoodParseServiceImpl(
            llmExtractor, ruleParser, foodRepository, allergyChecker, props, null);
    when(allergyChecker.loadUserAllergicIngredientIds(userId)).thenReturn(Set.of());
    when(allergyChecker.checkFoodAllergies(any(), any())).thenReturn(List.of());
  }

  @Test
  void ruleBasedParserSplitsMultiDishVietnameseUtteranceAndExtractsWeights() {
    ExtractedVoiceUtterance result =
        ruleParser.parse("Trưa nay tôi vừa ăn 1 chén cơm trắng và 200g thịt bò xào rau", 8);

    assertThat(result.inferredMealType()).isEqualTo(MealType.LUNCH);
    assertThat(result.items()).hasSize(2);
    assertThat(result.items().get(0).foodQuery()).isEqualTo("cơm trắng");
    assertThat(result.items().get(0).quantity()).isEqualByComparingTo("1");
    assertThat(result.items().get(0).unit()).isEqualTo("chén");
    assertThat(result.items().get(1).foodQuery()).isEqualTo("thịt bò xào rau");
    assertThat(result.items().get(1).explicitGrams()).isEqualByComparingTo("200.0");
  }

  @Test
  void ruleBasedParserHandlesVietnameseWordNumbersAndFractions() {
    ExtractedVoiceUtterance result =
        ruleParser.parse("Sáng nay ăn nửa cái bánh mì thịt với 2 lạng ức gà luộc", 8);

    assertThat(result.inferredMealType()).isEqualTo(MealType.BREAKFAST);
    assertThat(result.items()).hasSize(2);
    assertThat(result.items().get(0).quantity()).isEqualByComparingTo("0.5");
    assertThat(result.items().get(0).foodQuery()).isEqualTo("bánh mì thịt");
    assertThat(result.items().get(1).explicitGrams()).isEqualByComparingTo("200.0");
    assertThat(result.items().get(1).foodQuery()).isEqualTo("ức gà luộc");
  }

  @Test
  void parseTranscriptFallsBackToRuleBasedAndMatchesDbWithAllergyCheck() {
    when(llmExtractor.extract(any(), eq(8))).thenReturn(Optional.empty());

    Food shrimpNoodle = new Food();
    shrimpNoodle.setId(UUID.randomUUID());
    shrimpNoodle.setName("Bún tôm");
    shrimpNoodle.setNameUnaccented("bun tom");
    shrimpNoodle.setDefaultServingName("1 tô");
    shrimpNoodle.setDefaultServingGrams(new BigDecimal("400.0"));
    shrimpNoodle.setCaloriesPer100g(new BigDecimal("110.0"));
    shrimpNoodle.setProteinPer100g(new BigDecimal("7.5"));
    shrimpNoodle.setCarbsPer100g(new BigDecimal("15.0"));
    shrimpNoodle.setFatPer100g(new BigDecimal("2.0"));

    UUID shrimpId = UUID.randomUUID();
    when(allergyChecker.loadUserAllergicIngredientIds(userId)).thenReturn(Set.of(shrimpId));
    when(allergyChecker.checkFoodAllergies(eq(shrimpNoodle), any()))
        .thenReturn(List.of(new AllergicIngredientWarning(shrimpId, "SHELLFISH", "Tôm")));
    when(foodRepository.searchFoods(eq(userId), eq("bún tôm"), isNull(), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(shrimpNoodle)));

    VoiceFoodParseResponse response =
        service.parseTranscript(userId, "Sáng nay ăn 1 tô bún tôm", null);

    assertThat(response.parserMode()).isEqualTo("RULE_BASED");
    assertThat(response.inferredMealType()).isEqualTo(MealType.BREAKFAST);
    assertThat(response.items()).hasSize(1);

    VoiceFoodParseResponse.ParsedVoiceFoodItem item = response.items().getFirst();
    assertThat(item.matched()).isTrue();
    assertThat(item.foodId()).isEqualTo(shrimpNoodle.getId());
    assertThat(item.estimatedServingGrams()).isEqualByComparingTo("400.0");
    assertThat(item.estimatedCalories()).isEqualTo(440);
    assertThat(item.hasAllergyWarning()).isTrue();
    assertThat(item.allergicIngredients()).hasSize(1);
  }

  @Test
  void parseTranscriptUsesLlmExtractionWhenAvailable() {
    ExtractedVoiceUtterance llmUtterance =
        new ExtractedVoiceUtterance(
            MealType.DINNER,
            List.of(
                new ExtractedVoiceUtterance.ExtractedVoiceFood(
                    "100g cá hồi", "cá hồi", BigDecimal.ONE, "g", new BigDecimal("100.0"))));
    when(llmExtractor.extract(any(), eq(8))).thenReturn(Optional.of(llmUtterance));

    Food salmon = new Food();
    salmon.setId(UUID.randomUUID());
    salmon.setName("Cá hồi áp chảo");
    salmon.setNameUnaccented("ca hoi ap chao");
    salmon.setDefaultServingName("1 miếng");
    salmon.setDefaultServingGrams(new BigDecimal("120.0"));
    salmon.setCaloriesPer100g(new BigDecimal("208.0"));
    salmon.setProteinPer100g(new BigDecimal("20.0"));
    salmon.setCarbsPer100g(BigDecimal.ZERO);
    salmon.setFatPer100g(new BigDecimal("13.0"));

    when(foodRepository.searchFoods(eq(userId), eq("cá hồi"), isNull(), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(salmon)));

    VoiceFoodParseResponse response =
        service.parseTranscript(userId, "Tối ăn 100g cá hồi", null);

    assertThat(response.parserMode()).isEqualTo("LLM");
    assertThat(response.inferredMealType()).isEqualTo(MealType.DINNER);
    assertThat(response.items().getFirst().estimatedCalories()).isEqualTo(208);
    assertThat(response.items().getFirst().estimatedServingGrams()).isEqualByComparingTo("100.0");
  }

  @Test
  void ruleBasedParserIgnoresGreetingsAndMicTests() {
    when(llmExtractor.extract(any(), eq(8))).thenReturn(Optional.empty());

    VoiceFoodParseResponse response =
        service.parseTranscript(userId, "xin chào alo alo 1 2 3 4", null);

    assertThat(response.parserMode()).isEqualTo("RULE_BASED");
    assertThat(response.items()).isEmpty();
  }

  @Test
  void parseTranscriptTrustsEmptyLlmResultWithoutFallingBackToRuleBased() {
    when(llmExtractor.extract(any(), eq(8)))
        .thenReturn(Optional.of(new ExtractedVoiceUtterance(null, List.of())));

    VoiceFoodParseResponse response =
        service.parseTranscript(userId, "Hôm nay trời đẹp quá", null);

    assertThat(response.parserMode()).isEqualTo("LLM");
    assertThat(response.items()).isEmpty();
  }

  @Test
  void accentAwareScoringRejectsDiacriticFalsePositivesAndRanksAccentedMatchesHigher() {
    Food panSearedSalmon = new Food();
    panSearedSalmon.setId(UUID.randomUUID());
    panSearedSalmon.setName("Cá hồi áp chảo");
    panSearedSalmon.setNameUnaccented("ca hoi ap chao");

    Food porridge = new Food();
    porridge.setId(UUID.randomUUID());
    porridge.setName("Cháo lòng");
    porridge.setNameUnaccented("chao long");

    Food phoBo = new Food();
    phoBo.setId(UUID.randomUUID());
    phoBo.setName("Phở bò");
    phoBo.setNameUnaccented("pho bo");

    Food avocadoSmoothie = new Food();
    avocadoSmoothie.setId(UUID.randomUUID());
    avocadoSmoothie.setName("Sinh tố bơ");
    avocadoSmoothie.setNameUnaccented("sinh to bo");

    Food beef = new Food();
    beef.setId(UUID.randomUUID());
    beef.setName("Thịt bò");
    beef.setNameUnaccented("thit bo");

    assertThat(VoiceFoodParseServiceImpl.scoreFoodRelevance("xin chào", panSearedSalmon))
        .isLessThan(0.55);
    assertThat(VoiceFoodParseServiceImpl.scoreFoodRelevance("xin chào", porridge))
        .isLessThan(0.55);
    assertThat(VoiceFoodParseServiceImpl.scoreFoodRelevance("pho bo", phoBo))
        .isGreaterThanOrEqualTo(0.90);
    assertThat(VoiceFoodParseServiceImpl.scoreFoodRelevance("sinh tố bơ", avocadoSmoothie))
        .isGreaterThan(VoiceFoodParseServiceImpl.scoreFoodRelevance("sinh tố bơ", beef));
  }
}
