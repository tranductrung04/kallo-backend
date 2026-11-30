package com.healthcare.kallo.repository.food;

import com.healthcare.kallo.model.food.Food;
import com.healthcare.kallo.model.food.FoodIngredient;
import com.healthcare.kallo.model.food.enums.FoodCategory;
import com.healthcare.kallo.model.food.enums.FoodSource;
import com.healthcare.kallo.model.food.enums.FoodVisibility;
import com.healthcare.kallo.service.food.FoodValidation;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.jpa.domain.Specification;

public final class FoodSpecifications {
  private FoodSpecifications() {}

  public static Specification<Food> filterShared(
      String queryText,
      FoodCategory category,
      FoodSource source,
      FoodVisibility visibility,
      Boolean verified,
      Boolean hasImage,
      Boolean hasPrice,
      Boolean hasIngredients,
      Boolean allergenReviewed,
      Boolean mapped) {
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      predicates.add(cb.isNull(root.get("ownerUserId")));

      if (queryText != null && !queryText.isBlank()) {
        String unaccented = FoodValidation.normalizeUnaccented(queryText.trim().toLowerCase(Locale.ROOT));
        String pattern = "%" + IngredientSpecifications.escapeLike(unaccented) + "%";
        predicates.add(cb.like(root.get("nameUnaccented"), pattern, '\\'));
      }
      if (category != null) {
        predicates.add(cb.equal(root.get("category"), category));
      }
      if (source != null) {
        predicates.add(cb.equal(root.get("source"), source));
      }
      FoodVisibility effectiveVisibility = visibility == null ? FoodVisibility.ACTIVE : visibility;
      switch (effectiveVisibility) {
        case ACTIVE -> predicates.add(cb.isNull(root.get("deletedAt")));
        case HIDDEN -> predicates.add(cb.isNotNull(root.get("deletedAt")));
        case ALL -> {}
      }
      if (verified != null) {
        predicates.add(cb.equal(root.get("isVerified"), verified));
      }
      if (hasImage != null) {
        predicates.add(
            Boolean.TRUE.equals(hasImage)
                ? cb.and(cb.isNotNull(root.get("imageUrl")), cb.notEqual(root.get("imageUrl"), ""))
                : cb.or(cb.isNull(root.get("imageUrl")), cb.equal(root.get("imageUrl"), "")));
      }
      if (hasPrice != null) {
        predicates.add(
            Boolean.TRUE.equals(hasPrice)
                ? cb.isNotNull(root.get("referencePriceVnd"))
                : cb.isNull(root.get("referencePriceVnd")));
      }
      if (hasIngredients != null) {
        Subquery<Integer> subquery = query.subquery(Integer.class);
        Root<FoodIngredient> fi = subquery.from(FoodIngredient.class);
        subquery.select(cb.literal(1)).where(cb.equal(fi.get("food"), root));
        predicates.add(
            Boolean.TRUE.equals(hasIngredients) ? cb.exists(subquery) : cb.not(cb.exists(subquery)));
      }
      if (allergenReviewed != null) {
        predicates.add(
            Boolean.TRUE.equals(allergenReviewed)
                ? cb.isNotNull(root.get("allergenReviewedAt"))
                : cb.isNull(root.get("allergenReviewedAt")));
      }
      if (mapped != null) {
        predicates.add(
            Boolean.TRUE.equals(mapped)
                ? cb.isNotNull(root.get("vietfoodClassId"))
                : cb.isNull(root.get("vietfoodClassId")));
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }
}
