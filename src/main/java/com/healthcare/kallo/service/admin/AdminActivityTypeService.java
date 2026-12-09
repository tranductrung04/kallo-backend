package com.healthcare.kallo.service.admin;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.admin.CreateActivityTypeRequest;
import com.healthcare.kallo.dto.request.admin.UpdateActivityTypeRequest;
import com.healthcare.kallo.dto.response.admin.AdminActivityTypeDetail;
import com.healthcare.kallo.dto.response.admin.AdminActivityTypeItem;
import com.healthcare.kallo.model.act.ActivityType;
import com.healthcare.kallo.model.act.enums.ActivityCategory;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.repository.act.ActivityLogRepository;
import com.healthcare.kallo.repository.act.ActivityLogRepository.ActivityTypeUsageStats;
import com.healthcare.kallo.repository.act.ActivityTypeRepository;
import com.healthcare.kallo.repository.food.IngredientSpecifications;
import com.healthcare.kallo.service.act.ActivityCodeAliases;
import com.healthcare.kallo.service.act.ActivityImageStorageService;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AdminActivityTypeService {

  private static final String TARGET_TYPE = "ACTIVITY_TYPE";
  private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z][A-Z0-9_]{1,39}$");
  private static final BigDecimal MAX_MET = new BigDecimal("25.0");
  private static final BigDecimal LARGE_CHANGE_RATIO = new BigDecimal("0.30");
  private static final Set<String> ALLOWED_SORTS =
      Set.of("sortOrder", "code", "nameVi", "category", "metModerate");

  private final ActivityTypeRepository typeRepository;
  private final ActivityLogRepository logRepository;
  private final AdminAuditService auditService;
  private final ActivityImageStorageService imageStorageService;
  private final Clock clock;

  public AdminActivityTypeService(
      ActivityTypeRepository typeRepository,
      ActivityLogRepository logRepository,
      AdminAuditService auditService,
      ActivityImageStorageService imageStorageService,
      Clock clock) {
    this.typeRepository = typeRepository;
    this.logRepository = logRepository;
    this.auditService = auditService;
    this.imageStorageService = imageStorageService;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public PageResponse<AdminActivityTypeItem> list(
      String q,
      ActivityCategory category,
      Boolean active,
      boolean includeUsage,
      String sort,
      int page,
      int size) {
    if (page < 0 || size < 1 || size > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    if (q != null && q.trim().length() > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }

    Specification<ActivityType> spec =
        (root, query, cb) -> {
          List<Predicate> predicates = new ArrayList<>();
          if (q != null && !q.isBlank()) {
            String pattern =
                "%" + IngredientSpecifications.escapeLike(q.trim().toLowerCase(Locale.ROOT)) + "%";
            predicates.add(
                cb.or(
                    cb.like(cb.lower(root.get("code")), pattern, '\\'),
                    cb.like(cb.lower(root.get("nameVi")), pattern, '\\')));
          }
          if (category != null) {
            predicates.add(cb.equal(root.get("category"), category.name()));
          }
          if (active != null) {
            predicates.add(cb.equal(root.get("active"), active));
          }
          return cb.and(predicates.toArray(Predicate[]::new));
        };

    PageRequest pageable = PageRequest.of(page, size, parseSort(sort));
    Page<ActivityType> result = typeRepository.findAll(spec, pageable);

    Map<String, Long> usageCounts = new HashMap<>();
    if (includeUsage && !result.isEmpty()) {
      List<String> codes = result.getContent().stream().map(ActivityType::getCode).toList();
      for (Object[] row : logRepository.countActiveByActivityCodes(codes)) {
        usageCounts.put((String) row[0], ((Number) row[1]).longValue());
      }
    }

    List<AdminActivityTypeItem> items =
        result.getContent().stream()
            .map(
                t ->
                    new AdminActivityTypeItem(
                        t.getCode(),
                        t.getNameVi(),
                        ActivityCategory.valueOf(t.getCategory()),
                        t.getMetLight(),
                        t.getMetModerate(),
                        t.getMetVigorous(),
                        t.isHasDistance(),
                        t.getSortOrder(),
                        t.isActive(),
                        imageStorageService.resolveImageUrl(t.getImageUrl()),
                        ActivityCodeAliases.isCoreCode(t.getCode()),
                        includeUsage ? usageCounts.getOrDefault(t.getCode(), 0L) : null,
                        t.getVersion(),
                        t.getUpdatedAt()))
            .toList();

    return new PageResponse<>(
        items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
  }

  @Transactional(readOnly = true)
  public AdminActivityTypeDetail getDetail(String code) {
    ActivityType type = requireType(code);
    return toDetail(type);
  }

  @Transactional
  public AdminActivityTypeDetail create(
      UUID actorId, CreateActivityTypeRequest request, String ipAddress) {
    String code = validateCode(request.code());
    if (typeRepository.existsById(code) || ActivityCodeAliases.isAliasKey(code)) {
      throw new BusinessException(ErrorCode.ACTIVITY_TYPE_CODE_EXISTS);
    }
    String nameVi = validateNameVi(request.nameVi());
    if (typeRepository.existsByNameViIgnoreCase(nameVi)) {
      throw new BusinessException(ErrorCode.CATALOG_NAME_EXISTS);
    }

    BigDecimal metLight = validateOptionalMet(request.metLight(), "metLight");
    BigDecimal metModerate = validateRequiredMet(request.metModerate(), "metModerate");
    BigDecimal metVigorous = validateOptionalMet(request.metVigorous(), "metVigorous");
    validateMetOrder(metLight, metModerate, metVigorous);

    int sortOrder =
        request.sortOrder() == null
            ? Math.min(9999, typeRepository.findMaxSortOrder() + 1)
            : validateSortOrder(request.sortOrder());

    ActivityType entity = new ActivityType();
    entity.setCode(code);
    entity.setNameVi(nameVi);
    entity.setCategory(request.category().name());
    entity.setMetLight(metLight);
    entity.setMetModerate(metModerate);
    entity.setMetVigorous(metVigorous);
    entity.setHasDistance(Boolean.TRUE.equals(request.hasDistance()));
    entity.setSortOrder(sortOrder);
    entity.setActive(true);
    entity.setImageUrl(ActivityImageStorageService.normalizeExternalImageUrl(request.imageUrl()));
    entity.setUpdatedAt(Instant.now(clock));

    ActivityType saved = typeRepository.saveAndFlush(entity);
    auditService.record(
        actorId,
        AdminAction.ACTIVITY_TYPE_CREATED,
        TARGET_TYPE,
        auditTargetId(saved.getCode()),
        saved.getCode(),
        null,
        Map.of("after", snapshot(saved)),
        ipAddress);
    return toDetail(saved);
  }

  @Transactional
  public AdminActivityTypeDetail update(
      UUID actorId, String code, UpdateActivityTypeRequest request, String ipAddress) {
    ActivityType existing = requireType(code);
    if (!Objects.equals(existing.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }

    String nameVi = validateNameVi(request.nameVi());
    if (typeRepository.existsByNameViIgnoreCaseAndCodeNot(nameVi, code)) {
      throw new BusinessException(ErrorCode.CATALOG_NAME_EXISTS);
    }

    BigDecimal metLight = validateOptionalMet(request.metLight(), "metLight");
    BigDecimal metModerate = validateRequiredMet(request.metModerate(), "metModerate");
    BigDecimal metVigorous = validateOptionalMet(request.metVigorous(), "metVigorous");
    validateMetOrder(metLight, metModerate, metVigorous);
    int sortOrder = validateSortOrder(request.sortOrder());

    ActivityCategory oldCategory = ActivityCategory.valueOf(existing.getCategory());
    if (oldCategory != request.category()
        && (isStepCategory(oldCategory) || isStepCategory(request.category()))) {
      throw new BusinessException(ErrorCode.CATEGORY_CHANGE_NOT_ALLOWED);
    }

    Map<String, Object> largeChanges = new LinkedHashMap<>();
    collectLargeChange(largeChanges, "metLight", existing.getMetLight(), metLight);
    collectLargeChange(largeChanges, "metModerate", existing.getMetModerate(), metModerate);
    collectLargeChange(largeChanges, "metVigorous", existing.getMetVigorous(), metVigorous);
    if (!largeChanges.isEmpty() && !Boolean.TRUE.equals(request.confirmLargeChange())) {
      throw new BusinessException(ErrorCode.MET_CHANGE_NEEDS_CONFIRMATION, largeChanges);
    }

    boolean metChanged =
        !decimalEquals(existing.getMetLight(), metLight)
            || !decimalEquals(existing.getMetModerate(), metModerate)
            || !decimalEquals(existing.getMetVigorous(), metVigorous);
    boolean hasDistanceChanged = existing.isHasDistance() != Boolean.TRUE.equals(request.hasDistance());
    String previousImageUrl = existing.getImageUrl();
    String candidateImageUrl = previewUpdatedImageUrl(previousImageUrl, request.imageUrl());
    boolean imageChanged = !Objects.equals(previousImageUrl, candidateImageUrl);
    boolean otherChanged =
        !Objects.equals(existing.getNameVi(), nameVi)
            || oldCategory != request.category()
            || existing.getSortOrder() != sortOrder
            || imageChanged;

    if (!metChanged && !hasDistanceChanged && !otherChanged) {
      return toDetail(existing);
    }

    String reason = null;
    if (metChanged || hasDistanceChanged) {
      reason = requireReason(request.reason());
    } else if (request.reason() != null && !request.reason().isBlank()) {
      reason = requireReason(request.reason());
    }

    Map<String, Object> before = snapshot(existing);
    existing.setNameVi(nameVi);
    existing.setCategory(request.category().name());
    existing.setMetLight(metLight);
    existing.setMetModerate(metModerate);
    existing.setMetVigorous(metVigorous);
    existing.setHasDistance(Boolean.TRUE.equals(request.hasDistance()));
    existing.setSortOrder(sortOrder);
    String keyToDelete = resolveUpdatedImageUrl(existing, previousImageUrl, request.imageUrl());
    existing.setUpdatedAt(Instant.now(clock));

    ActivityType saved = typeRepository.saveAndFlush(existing);
    if (keyToDelete != null) {
      imageStorageService.deleteIfManaged(keyToDelete);
    }
    Map<String, Object> after = snapshot(saved);
    Map<String, Object> metadata = diffMetadata(before, after);
    if (reason != null) {
      metadata.put("reason", reason);
    }

    auditService.record(
        actorId,
        AdminAction.ACTIVITY_TYPE_UPDATED,
        TARGET_TYPE,
        auditTargetId(saved.getCode()),
        saved.getCode(),
        reason,
        metadata,
        ipAddress);
    return toDetail(saved);
  }

  @Transactional
  public AdminActivityTypeDetail deactivate(
      UUID actorId, String code, String reason, String ipAddress) {
    ActivityType existing = requireType(code);
    if (ActivityCodeAliases.isCoreCode(existing.getCode())) {
      throw new BusinessException(ErrorCode.ACTIVITY_TYPE_PROTECTED);
    }
    if (!existing.isActive()) {
      return toDetail(existing);
    }
    String normalizedReason = requireReason(reason);
    existing.setActive(false);
    existing.setUpdatedAt(Instant.now(clock));
    ActivityType saved = typeRepository.saveAndFlush(existing);

    auditService.record(
        actorId,
        AdminAction.ACTIVITY_TYPE_STATUS_CHANGED,
        TARGET_TYPE,
        auditTargetId(saved.getCode()),
        saved.getCode(),
        normalizedReason,
        Map.of("from", true, "to", false, "reason", normalizedReason),
        ipAddress);
    return toDetail(saved);
  }

  @Transactional
  public AdminActivityTypeDetail activate(
      UUID actorId, String code, String reason, String ipAddress) {
    ActivityType existing = requireType(code);
    if (existing.isActive()) {
      return toDetail(existing);
    }
    String normalizedReason = requireReason(reason);
    existing.setActive(true);
    existing.setUpdatedAt(Instant.now(clock));
    ActivityType saved = typeRepository.saveAndFlush(existing);

    auditService.record(
        actorId,
        AdminAction.ACTIVITY_TYPE_STATUS_CHANGED,
        TARGET_TYPE,
        auditTargetId(saved.getCode()),
        saved.getCode(),
        normalizedReason,
        Map.of("from", false, "to", true, "reason", normalizedReason),
        ipAddress);
    return toDetail(saved);
  }

  @Transactional
  public AdminActivityTypeDetail uploadImage(
      UUID actorId, String code, MultipartFile file, String ipAddress) {
    ActivityType existing = requireType(code);
    String previousImageUrl = existing.getImageUrl();
    String newObjectKey = imageStorageService.uploadActivityImage(existing.getCode(), file);
    existing.setImageUrl(newObjectKey);
    existing.setUpdatedAt(Instant.now(clock));

    ActivityType saved;
    try {
      saved = typeRepository.saveAndFlush(existing);
    } catch (RuntimeException e) {
      imageStorageService.deleteIfManaged(newObjectKey);
      throw e;
    }

    if (!newObjectKey.equals(previousImageUrl)) {
      imageStorageService.deleteIfManaged(previousImageUrl);
    }
    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("previousImageUrl", previousImageUrl);
    metadata.put("newImageUrl", newObjectKey);
    auditService.record(
        actorId,
        AdminAction.ACTIVITY_TYPE_UPDATED,
        TARGET_TYPE,
        auditTargetId(saved.getCode()),
        saved.getCode(),
        null,
        metadata,
        ipAddress);
    return toDetail(saved);
  }

  @Transactional
  public void deleteImage(UUID actorId, String code, String ipAddress) {
    ActivityType existing = requireType(code);
    String previousImageUrl = existing.getImageUrl();
    if (previousImageUrl == null) {
      return;
    }
    existing.setImageUrl(null);
    existing.setUpdatedAt(Instant.now(clock));
    typeRepository.saveAndFlush(existing);
    imageStorageService.deleteIfManaged(previousImageUrl);

    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("previousImageUrl", previousImageUrl);
    metadata.put("newImageUrl", null);
    auditService.record(
        actorId,
        AdminAction.ACTIVITY_TYPE_UPDATED,
        TARGET_TYPE,
        auditTargetId(existing.getCode()),
        existing.getCode(),
        null,
        metadata,
        ipAddress);
  }

  private ActivityType requireType(String code) {
    return typeRepository
        .findById(code)
        .orElseThrow(() -> new BusinessException(ErrorCode.ACTIVITY_TYPE_NOT_FOUND));
  }

  private AdminActivityTypeDetail toDetail(ActivityType t) {
    ActivityTypeUsageStats stats = logRepository.getUsageStatsByCode(t.getCode());
    long usageCount = stats != null ? stats.getUsageCount() : 0L;
    long distinctUsers = stats != null ? stats.getDistinctUsers() : 0L;
    Instant lastUsedAt = stats != null ? stats.getLastUsedAt() : null;
    return new AdminActivityTypeDetail(
        t.getCode(),
        t.getNameVi(),
        ActivityCategory.valueOf(t.getCategory()),
        t.getMetLight(),
        t.getMetModerate(),
        t.getMetVigorous(),
        t.isHasDistance(),
        t.getSortOrder(),
        t.isActive(),
        imageStorageService.resolveImageUrl(t.getImageUrl()),
        ActivityCodeAliases.isCoreCode(t.getCode()),
        ActivityCodeAliases.aliasesFor(t.getCode()),
        usageCount,
        distinctUsers,
        lastUsedAt,
        t.getVersion(),
        t.getUpdatedAt());
  }

  private static String validateCode(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, Map.of("code", "must not be blank"));
    }
    String trimmed = raw.trim();
    if (!CODE_PATTERN.matcher(trimmed).matches()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("code", "must match ^[A-Z][A-Z0-9_]{1,39}$"));
    }
    return trimmed;
  }

  private static String validateNameVi(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("nameVi", "must not be blank"));
    }
    String trimmed = raw.trim();
    if (trimmed.length() < 2 || trimmed.length() > 100) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("nameVi", "size must be between 2 and 100"));
    }
    for (int i = 0; i < trimmed.length(); i++) {
      if (Character.isISOControl(trimmed.charAt(i))) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR,
            Map.of("nameVi", "must not contain newlines or control characters"));
      }
    }
    return trimmed;
  }

  private static BigDecimal validateOptionalMet(BigDecimal value, String field) {
    if (value == null) {
      return null;
    }
    return validateRequiredMet(value, field);
  }

  private static BigDecimal validateRequiredMet(BigDecimal value, String field) {
    if (value == null) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, Map.of(field, "must not be null"));
    }
    BigDecimal stripped = value.stripTrailingZeros();
    if (stripped.scale() > 1) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of(field, "must have at most 1 decimal place"));
    }
    if (value.compareTo(BigDecimal.ZERO) <= 0 || value.compareTo(MAX_MET) > 0) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of(field, "must be > 0 and <= 25.0"));
    }
    return value.setScale(1, java.math.RoundingMode.UNNECESSARY);
  }

  private static void validateMetOrder(
      BigDecimal metLight, BigDecimal metModerate, BigDecimal metVigorous) {
    if (metLight != null && metLight.compareTo(metModerate) > 0) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("metLight", "metLight must be <= metModerate"));
    }
    if (metVigorous != null && metVigorous.compareTo(metModerate) < 0) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("metVigorous", "metVigorous must be >= metModerate"));
    }
  }

  private static int validateSortOrder(Integer sortOrder) {
    if (sortOrder == null || sortOrder < 0 || sortOrder > 9999) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("sortOrder", "must be between 0 and 9999"));
    }
    return sortOrder;
  }

  private static boolean isStepCategory(ActivityCategory category) {
    return category == ActivityCategory.WALKING || category == ActivityCategory.RUNNING;
  }

  private static void collectLargeChange(
      Map<String, Object> target, String field, BigDecimal oldVal, BigDecimal newVal) {
    if (oldVal == null || newVal == null) {
      return;
    }
    BigDecimal delta = newVal.subtract(oldVal).abs();
    BigDecimal threshold = oldVal.multiply(LARGE_CHANGE_RATIO);
    if (delta.compareTo(threshold) > 0) {
      target.put(field, Map.of("old", oldVal, "new", newVal));
    }
  }

  private static String requireReason(String reason) {
    if (reason == null || reason.isBlank()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("reason", "must not be blank"));
    }
    String trimmed = reason.trim();
    if (trimmed.length() < 5 || trimmed.length() > 500) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("reason", "size must be between 5 and 500"));
    }
    return trimmed;
  }

  private static Sort parseSort(String sort) {
    if (sort == null || sort.isBlank()) {
      return Sort.by(Sort.Order.asc("sortOrder"), Sort.Order.asc("code"));
    }
    String[] parts = sort.split(",", -1);
    if (parts.length > 2) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    String property = parts[0].trim();
    if (!ALLOWED_SORTS.contains(property)) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    Sort.Direction direction = Sort.Direction.ASC;
    if (parts.length == 2 && !parts[1].isBlank()) {
      String dir = parts[1].trim().toLowerCase(Locale.ROOT);
      if ("asc".equals(dir)) {
        direction = Sort.Direction.ASC;
      } else if ("desc".equals(dir)) {
        direction = Sort.Direction.DESC;
      } else {
        throw new BusinessException(ErrorCode.INVALID_PARAMETER);
      }
    }
    return Sort.by(new Sort.Order(direction, property), Sort.Order.asc("code"));
  }

  public static UUID auditTargetId(String code) {
    return UUID.nameUUIDFromBytes(("activity_type:" + code).getBytes(StandardCharsets.UTF_8));
  }

  private static Map<String, Object> snapshot(ActivityType t) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("code", t.getCode());
    m.put("nameVi", t.getNameVi());
    m.put("category", t.getCategory());
    m.put("metLight", t.getMetLight());
    m.put("metModerate", t.getMetModerate());
    m.put("metVigorous", t.getMetVigorous());
    m.put("hasDistance", t.isHasDistance());
    m.put("sortOrder", t.getSortOrder());
    m.put("active", t.isActive());
    m.put("imageUrl", t.getImageUrl());
    return m;
  }

  private String previewUpdatedImageUrl(String previousImageUrl, String requestedImageUrl) {
    if (requestedImageUrl == null) {
      return imageStorageService.isManagedKey(previousImageUrl) ? previousImageUrl : null;
    }
    if (requestedImageUrl.isBlank()) {
      return null;
    }
    if (imageStorageService.isPresignedUrlForKey(requestedImageUrl, previousImageUrl)) {
      return previousImageUrl;
    }
    return ActivityImageStorageService.normalizeExternalImageUrl(requestedImageUrl);
  }

  private String resolveUpdatedImageUrl(
      ActivityType entity, String previousImageUrl, String requestedImageUrl) {
    if (requestedImageUrl == null) {
      if (imageStorageService.isManagedKey(previousImageUrl)) {
        return null;
      }
      entity.setImageUrl(null);
      return null;
    }
    if (requestedImageUrl.isBlank()) {
      entity.setImageUrl(null);
      return imageStorageService.isManagedKey(previousImageUrl) ? previousImageUrl : null;
    }
    if (imageStorageService.isPresignedUrlForKey(requestedImageUrl, previousImageUrl)) {
      return null;
    }
    entity.setImageUrl(ActivityImageStorageService.normalizeExternalImageUrl(requestedImageUrl));
    return imageStorageService.isManagedKey(previousImageUrl) ? previousImageUrl : null;
  }

  private static Map<String, Object> diffMetadata(
      Map<String, Object> before, Map<String, Object> after) {
    Map<String, Object> changedBefore = new LinkedHashMap<>();
    Map<String, Object> changedAfter = new LinkedHashMap<>();
    for (String key : after.keySet()) {
      Object bVal = before.get(key);
      Object aVal = after.get(key);
      boolean differs =
          (bVal instanceof BigDecimal bDec && aVal instanceof BigDecimal aDec)
              ? bDec.compareTo(aDec) != 0
              : !Objects.equals(bVal, aVal);
      if (differs) {
        changedBefore.put(key, bVal);
        changedAfter.put(key, aVal);
      }
    }
    Map<String, Object> meta = new LinkedHashMap<>();
    meta.put("before", changedBefore);
    meta.put("after", changedAfter);
    return meta;
  }

  private static boolean decimalEquals(BigDecimal a, BigDecimal b) {
    if (a == null && b == null) return true;
    if (a == null || b == null) return false;
    return a.compareTo(b) == 0;
  }
}
