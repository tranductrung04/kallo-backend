package com.healthcare.kallo.repository.food;

import com.healthcare.kallo.model.food.Ingredient;
import com.healthcare.kallo.service.food.FoodValidation;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.jpa.domain.Specification;

public final class IngredientSpecifications {
  private IngredientSpecifications() {}

  public static Specification<Ingredient> filterShared(
      String queryText, Boolean allergen, Boolean active) {
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      predicates.add(cb.isNull(root.get("ownerUserId")));
      if (queryText != null && !queryText.isBlank()) {
        String rawTrimmed = queryText.trim().toLowerCase(Locale.ROOT);
        String unaccented = FoodValidation.normalizeUnaccented(rawTrimmed);
        String namePattern = "%" + escapeLike(unaccented) + "%";
        String codePattern = "%" + escapeLike(rawTrimmed) + "%";
        predicates.add(
            cb.or(
                cb.like(root.get("nameUnaccented"), namePattern, '\\'),
                cb.like(cb.lower(root.get("code")), codePattern, '\\')));
      }
      if (allergen != null) {
        predicates.add(cb.equal(root.get("isAllergen"), allergen));
      }
      if (active != null) {
        predicates.add(cb.equal(root.get("isActive"), active));
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }

  public static String escapeLike(String value) {
    return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
