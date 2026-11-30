package com.healthcare.kallo.service.sys;

import com.healthcare.kallo.config.AdminNotificationProperties;
import com.healthcare.kallo.dto.request.sys.NotificationAudienceFilterRequest;
import com.healthcare.kallo.dto.response.sys.AdminNotificationAudienceEstimateResponse;
import com.healthcare.kallo.dto.response.sys.AdminNotificationAudienceOptionsResponse;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.model.profile.UserHealthProfile;
import com.healthcare.kallo.model.profile.enums.GoalType;
import com.healthcare.kallo.model.sys.DeviceToken;
import com.healthcare.kallo.model.sys.enums.DevicePlatform;
import com.healthcare.kallo.repository.sys.DeviceTokenRepository;
import com.healthcare.kallo.service.sys.AdminNotificationSupport.NormalizedAudience;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminNotificationAudienceService {
  private final DeviceTokenRepository deviceTokens;
  private final AdminNotificationProperties adminProperties;
  private final EntityManager entityManager;

  public AdminNotificationAudienceService(
      DeviceTokenRepository deviceTokens,
      AdminNotificationProperties adminProperties,
      EntityManager entityManager) {
    this.deviceTokens = deviceTokens;
    this.adminProperties = adminProperties;
    this.entityManager = entityManager;
  }

  @Transactional(readOnly = true)
  public AdminNotificationAudienceOptionsResponse getAudienceOptions() {
    return new AdminNotificationAudienceOptionsResponse(
        List.of(DevicePlatform.values()),
        deviceTokens.findDistinctAppVersions(),
        List.of(GoalType.values()),
        adminProperties.broadcastEnabled(),
        adminProperties.largeAudienceConfirmationThreshold());
  }

  @Transactional(readOnly = true)
  public AdminNotificationAudienceEstimateResponse estimate(NotificationAudienceFilterRequest rawFilter) {
    NormalizedAudience audience = AdminNotificationSupport.normalizeAudience(rawFilter);
    return estimate(audience);
  }

  @Transactional(readOnly = true)
  public AdminNotificationAudienceEstimateResponse estimate(NormalizedAudience audience) {
    long estimatedUsers = countMatchingUsers(audience);
    Map<DevicePlatform, Long> byPlatform = countMatchingDevicesByPlatform(audience);
    long estimatedPushDevices = byPlatform.values().stream().mapToLong(Long::longValue).sum();
    Map<GoalType, Long> byGoal = countMatchingUsersByGoal(audience);
    boolean requiresConfirmation =
        estimatedUsers >= adminProperties.largeAudienceConfirmationThreshold();
    return new AdminNotificationAudienceEstimateResponse(
        estimatedUsers, estimatedPushDevices, requiresConfirmation, byPlatform, byGoal);
  }

  @Transactional(readOnly = true)
  public long countMatchingUsers(NormalizedAudience audience) {
    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<Long> cq = cb.createQuery(Long.class);
    Root<User> u = cq.from(User.class);
    cq.select(cb.count(u.get("id")));
    List<Predicate> predicates = userPredicates(cb, cq, u, audience);
    cq.where(predicates.toArray(Predicate[]::new));
    return entityManager.createQuery(cq).getSingleResult();
  }

  @Transactional(readOnly = true)
  public List<User> findNextBatch(NormalizedAudience audience, UUID afterUserId, int batchSize) {
    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<User> cq = cb.createQuery(User.class);
    Root<User> u = cq.from(User.class);
    cq.select(u);
    List<Predicate> predicates = userPredicates(cb, cq, u, audience);
    if (afterUserId != null) {
      predicates.add(cb.greaterThan(u.get("id"), afterUserId));
    }
    cq.where(predicates.toArray(Predicate[]::new));
    cq.orderBy(cb.asc(u.get("id")));
    return entityManager.createQuery(cq).setMaxResults(batchSize).getResultList();
  }

  private Map<DevicePlatform, Long> countMatchingDevicesByPlatform(NormalizedAudience audience) {
    Map<DevicePlatform, Long> result = new EnumMap<>(DevicePlatform.class);
    for (DevicePlatform p : DevicePlatform.values()) {
      result.put(p, 0L);
    }
    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<Object[]> cq = cb.createQuery(Object[].class);
    Root<DeviceToken> dt = cq.from(DeviceToken.class);
    Subquery<UUID> userSub = cq.subquery(UUID.class);
    Root<User> u = userSub.from(User.class);
    userSub.select(u.get("id"));
    List<Predicate> userPreds = userPredicates(cb, cq, u, audience);
    userPreds.add(cb.equal(u.get("id"), dt.get("userId")));
    userSub.where(userPreds.toArray(Predicate[]::new));

    List<Predicate> dtPreds = new ArrayList<>();
    dtPreds.add(cb.exists(userSub));
    if (!audience.platforms().isEmpty()) {
      dtPreds.add(dt.get("platform").in(audience.platforms()));
    }
    if (!audience.appVersions().isEmpty()) {
      dtPreds.add(dt.get("appVersion").in(audience.appVersions()));
    }
    cq.multiselect(dt.get("platform"), cb.count(dt.get("id")));
    cq.where(dtPreds.toArray(Predicate[]::new));
    cq.groupBy(dt.get("platform"));
    for (Object[] row : entityManager.createQuery(cq).getResultList()) {
      result.put((DevicePlatform) row[0], ((Number) row[1]).longValue());
    }
    return result;
  }

  private Map<GoalType, Long> countMatchingUsersByGoal(NormalizedAudience audience) {
    Map<GoalType, Long> result = new EnumMap<>(GoalType.class);
    for (GoalType g : GoalType.values()) {
      result.put(g, 0L);
    }
    CriteriaBuilder cb = entityManager.getCriteriaBuilder();
    CriteriaQuery<Object[]> cq = cb.createQuery(Object[].class);
    Root<UserHealthProfile> profile = cq.from(UserHealthProfile.class);

    Subquery<UUID> userSub = cq.subquery(UUID.class);
    Root<User> u = userSub.from(User.class);
    userSub.select(u.get("id"));
    List<Predicate> userPreds = userPredicates(cb, cq, u, audience);
    userPreds.add(cb.equal(u.get("id"), profile.get("userId")));
    userSub.where(userPreds.toArray(Predicate[]::new));

    cq.multiselect(profile.get("goalType"), cb.count(profile.get("userId")));
    cq.where(cb.exists(userSub));
    cq.groupBy(profile.get("goalType"));
    for (Object[] row : entityManager.createQuery(cq).getResultList()) {
      result.put((GoalType) row[0], ((Number) row[1]).longValue());
    }
    return result;
  }

  private static List<Predicate> userPredicates(
      CriteriaBuilder cb,
      CriteriaQuery<?> query,
      Root<User> u,
      NormalizedAudience audience) {
    List<Predicate> predicates = new ArrayList<>();
    predicates.add(cb.equal(u.get("role"), Role.USER));
    predicates.add(cb.equal(u.get("status"), UserStatus.ACTIVE));
    predicates.add(cb.isTrue(u.get("emailVerified")));

    if (audience.hasDeviceFilter()) {
      Subquery<UUID> devSub = query.subquery(UUID.class);
      Root<DeviceToken> dt = devSub.from(DeviceToken.class);
      List<Predicate> devPreds = new ArrayList<>();
      devPreds.add(cb.equal(dt.get("userId"), u.get("id")));
      if (!audience.platforms().isEmpty()) {
        devPreds.add(dt.get("platform").in(audience.platforms()));
      }
      if (!audience.appVersions().isEmpty()) {
        devPreds.add(dt.get("appVersion").in(audience.appVersions()));
      }
      devSub.select(dt.get("userId")).where(devPreds.toArray(Predicate[]::new));
      predicates.add(cb.exists(devSub));
    }

    if (!audience.goals().isEmpty()) {
      Subquery<UUID> profSub = query.subquery(UUID.class);
      Root<UserHealthProfile> p = profSub.from(UserHealthProfile.class);
      profSub
          .select(p.get("userId"))
          .where(cb.equal(p.get("userId"), u.get("id")), p.get("goalType").in(audience.goals()));
      predicates.add(cb.exists(profSub));
    }

    return predicates;
  }
}
