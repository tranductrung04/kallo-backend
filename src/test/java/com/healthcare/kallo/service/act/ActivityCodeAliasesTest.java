package com.healthcare.kallo.service.act;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class ActivityCodeAliasesTest {

  @Test
  void allLegacyAliasesMapToExpectedTargetCodes() {
    Map<String, String> expected =
        Map.ofEntries(
            Map.entry("walking", "WALK_BRISK"),
            Map.entry("running", "RUN_8KMH"),
            Map.entry("cycling", "CYCLING_MODERATE"),
            Map.entry("swimming", "SWIM_GENERAL"),
            Map.entry("gym", "WEIGHT_TRAINING"),
            Map.entry("yoga", "YOGA_HATHA"),
            Map.entry("badminton", "BADMINTON"),
            Map.entry("pickleball", "PICKLEBALL"),
            Map.entry("football", "SOCCER"),
            Map.entry("jump_rope", "JUMP_ROPE"),
            Map.entry("other", "GENERAL_WORKOUT"),
            Map.entry("d_walking", "WALK_BRISK"),
            Map.entry("d_cycling", "CYCLING_MODERATE"),
            Map.entry("d_hiking", "HIKING"),
            Map.entry("b_soccer", "SOCCER"),
            Map.entry("b_basketball", "BASKETBALL"),
            Map.entry("b_table_tennis", "TABLE_TENNIS"),
            Map.entry("b_swimming", "SWIM_GENERAL"),
            Map.entry("c_badminton", "BADMINTON"),
            Map.entry("c_running", "RUNNING_FAST"),
            Map.entry("c_jogging", "JOGGING"),
            Map.entry("n_jump_rope", "JUMP_ROPE"),
            Map.entry("p_pickleball", "PICKLEBALL"),
            Map.entry("t_weight_training", "WEIGHT_TRAINING"),
            Map.entry("y_yoga", "YOGA_HATHA"));

    assertThat(ActivityCodeAliases.allAliases()).containsExactlyInAnyOrderEntriesOf(expected);
    expected.forEach(
        (alias, target) -> {
          assertThat(ActivityCodeAliases.normalizeCode(alias)).isEqualTo(target);
          assertThat(ActivityCodeAliases.isCoreCode(target)).isTrue();
        });
    assertThat(ActivityCodeAliases.coreCodes()).hasSize(16);
    assertThat(ActivityCodeAliases.normalizeCode("x_custom_sport")).isEqualTo("CUSTOM_SPORT");
  }
}
