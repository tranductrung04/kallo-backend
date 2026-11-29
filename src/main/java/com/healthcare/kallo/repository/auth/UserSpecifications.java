package com.healthcare.kallo.repository.auth;

import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.AuthProvider;
import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.jpa.domain.Specification;

public final class UserSpecifications {
  private UserSpecifications() {}

  public static Specification<User> filter(
      String queryText,
      UserStatus status,
      Role role,
      AuthProvider authProvider,
      Boolean googleLinked,
      Boolean emailVerified,
      Instant createdFrom,
      Instant createdTo) {
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      if (queryText != null && !queryText.isBlank()) {
        String pattern = "%" + escapeLike(queryText.trim().toLowerCase(Locale.ROOT)) + "%";
        predicates.add(
            cb.or(
                cb.like(cb.lower(root.get("email")), pattern, '\\'),
                cb.like(cb.lower(root.get("displayName")), pattern, '\\')));
      }
      if (status != null) {
        predicates.add(cb.equal(root.get("status"), status));
      }
      if (role != null) {
        predicates.add(cb.equal(root.get("role"), role));
      }
      if (authProvider != null) {
        predicates.add(cb.equal(root.get("authProvider"), authProvider));
      }
      if (googleLinked != null) {
        predicates.add(
            Boolean.TRUE.equals(googleLinked)
                ? cb.isNotNull(root.get("googleSub"))
                : cb.isNull(root.get("googleSub")));
      }
      if (emailVerified != null) {
        predicates.add(cb.equal(root.get("emailVerified"), emailVerified));
      }
      if (createdFrom != null) {
        predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), createdFrom));
      }
      if (createdTo != null) {
        predicates.add(cb.lessThan(root.get("createdAt"), createdTo));
      }
      return cb.and(predicates.toArray(Predicate[]::new));
    };
  }

  static String escapeLike(String value) {
    return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
