package com.healthcare.kallo.service.admin;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.admin.CreateChronicConditionRequest;
import com.healthcare.kallo.dto.request.admin.UpdateChronicConditionRequest;
import com.healthcare.kallo.dto.response.admin.AdminChronicConditionDetail;
import com.healthcare.kallo.dto.response.admin.AdminChronicConditionItem;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.profile.ChronicCondition;
import com.healthcare.kallo.repository.food.IngredientSpecifications;
import com.healthcare.kallo.repository.profile.ChronicConditionRepository;
import com.healthcare.kallo.repository.profile.UserChronicConditionRepository;
import com.healthcare.kallo.service.profile.ChronicConditionRules;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminChronicConditionService {

  private static final String TARGET_TYPE = "CHRONIC_CONDITION";
  private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Z][A-Z0-9_]{1,49}$");

  private final ChronicConditionRepository conditionRepository;
  private final UserChronicConditionRepository userConditionRepository;
  private final AdminAuditService auditService;
  private final Clock clock;

  public AdminChronicConditionService(
      ChronicConditionRepository conditionRepository,
      UserChronicConditionRepository userConditionRepository,
      AdminAuditService auditService,
      Clock clock) {
    this.conditionRepository = conditionRepository;
    this.userConditionRepository = userConditionRepository;
    this.auditService = auditService;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public PageResponse<AdminChronicConditionItem> list(
      String q, Boolean active, boolean includeUsage, int page, int size) {
    if (page < 0 || size < 1 || size > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    if (q != null && q.trim().length() > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }

    Specification<ChronicCondition> spec =
        (root, query, cb) -> {
          List<Predicate> predicates = new ArrayList<>();
          if (q != null && !q.isBlank()) {
            String pattern =
                "%" + IngredientSpecifications.escapeLike(q.trim().toLowerCase(Locale.ROOT)) + "%";
            predicates.add(
                cb.or(
                    cb.like(cb.lower(root.get("code")), pattern, '\\'),
                    cb.like(cb.lower(root.get("name")), pattern, '\\')));
          }
          if (active != null) {
            predicates.add(cb.equal(root.get("isActive"), active));
          }
          return cb.and(predicates.toArray(Predicate[]::new));
        };

    PageRequest pageable =
        PageRequest.of(page, size, Sort.by(Sort.Order.asc("name"), Sort.Order.asc("code")));
    Page<ChronicCondition> result = conditionRepository.findAll(spec, pageable);

    Map<UUID, Long> usageCounts = new HashMap<>();
    if (includeUsage && !result.isEmpty()) {
      List<UUID> ids = result.getContent().stream().map(ChronicCondition::getId).toList();
      for (Object[] row : userConditionRepository.countUsersByConditionIds(ids)) {
        usageCounts.put((UUID) row[0], ((Number) row[1]).longValue());
      }
    }

    List<AdminChronicConditionItem> items =
        result.getContent().stream()
            .map(
                c ->
                    new AdminChronicConditionItem(
                        c.getId(),
                        c.getCode(),
                        c.getName(),
                        c.getDescription(),
                        c.isActive(),
                        ChronicConditionRules.hasMenuRules(c.getCode()),
                        ChronicConditionRules.effectOf(c.getCode()),
                        includeUsage ? usageCounts.getOrDefault(c.getId(), 0L) : null,
                        c.getVersion(),
                        c.getCreatedAt(),
                        c.getUpdatedAt()))
            .toList();

    return new PageResponse<>(
        items, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
  }

  @Transactional(readOnly = true)
  public AdminChronicConditionDetail getDetail(UUID id) {
    ChronicCondition condition = requireCondition(id);
    long count = userConditionRepository.countByConditionId(id);
    return toDetail(condition, count, null);
  }

  @Transactional
  public AdminChronicConditionDetail create(
      UUID actorId, CreateChronicConditionRequest request, String ipAddress) {
    String code = validateCode(request.code());
    if (conditionRepository.existsByCodeIgnoreCase(code)) {
      throw new BusinessException(ErrorCode.CHRONIC_CONDITION_CODE_EXISTS);
    }
    String name = validateName(request.name());
    if (conditionRepository.existsByNameIgnoreCase(name)) {
      throw new BusinessException(ErrorCode.CATALOG_NAME_EXISTS);
    }
    String description = normalizeDescription(request.description());

    Instant now = Instant.now(clock);
    ChronicCondition entity = new ChronicCondition();
    entity.setCode(code);
    entity.setName(name);
    entity.setDescription(description);
    entity.setActive(true);
    entity.setUpdatedAt(now);

    ChronicCondition saved = conditionRepository.saveAndFlush(entity);
    auditService.record(
        actorId,
        AdminAction.CHRONIC_CONDITION_CREATED,
        TARGET_TYPE,
        saved.getId(),
        saved.getCode(),
        null,
        Map.of("after", snapshot(saved)),
        ipAddress);
    return toDetail(saved, 0L, null);
  }

  @Transactional
  public AdminChronicConditionDetail update(
      UUID actorId, UUID id, UpdateChronicConditionRequest request, String ipAddress) {
    ChronicCondition condition = requireCondition(id);
    if (!Objects.equals(condition.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }
    String name = validateName(request.name());
    if (conditionRepository.existsByNameIgnoreCaseAndIdNot(name, id)) {
      throw new BusinessException(ErrorCode.CATALOG_NAME_EXISTS);
    }
    String description = normalizeDescription(request.description());

    boolean nameChanged = !Objects.equals(condition.getName(), name);
    boolean descChanged = !Objects.equals(condition.getDescription(), description);
    if (!nameChanged && !descChanged) {
      long count = userConditionRepository.countByConditionId(id);
      return toDetail(condition, count, null);
    }

    String reason = requireReason(request.reason());
    Map<String, Object> before = snapshot(condition);
    condition.setName(name);
    condition.setDescription(description);
    condition.setUpdatedAt(Instant.now(clock));

    ChronicCondition saved = conditionRepository.saveAndFlush(condition);
    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("before", before);
    metadata.put("after", snapshot(saved));
    metadata.put("reason", reason);
    auditService.record(
        actorId,
        AdminAction.CHRONIC_CONDITION_UPDATED,
        TARGET_TYPE,
        saved.getId(),
        saved.getCode(),
        reason,
        metadata,
        ipAddress);
    long count = userConditionRepository.countByConditionId(id);
    return toDetail(saved, count, null);
  }

  @Transactional
  public AdminChronicConditionDetail deactivate(
      UUID actorId, UUID id, String reason, String ipAddress) {
    ChronicCondition condition = requireCondition(id);
    long count = userConditionRepository.countByConditionId(id);
    if (!condition.isActive()) {
      return toDetail(condition, count, count);
    }
    String normalizedReason = requireReason(reason);
    condition.setActive(false);
    condition.setUpdatedAt(Instant.now(clock));
    ChronicCondition saved = conditionRepository.saveAndFlush(condition);

    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("from", true);
    metadata.put("to", false);
    metadata.put("affectedUsers", count);
    metadata.put("reason", normalizedReason);
    auditService.record(
        actorId,
        AdminAction.CHRONIC_CONDITION_STATUS_CHANGED,
        TARGET_TYPE,
        saved.getId(),
        saved.getCode(),
        normalizedReason,
        metadata,
        ipAddress);
    return toDetail(saved, count, count);
  }

  @Transactional
  public AdminChronicConditionDetail activate(
      UUID actorId, UUID id, String reason, String ipAddress) {
    ChronicCondition condition = requireCondition(id);
    long count = userConditionRepository.countByConditionId(id);
    if (condition.isActive()) {
      return toDetail(condition, count, null);
    }
    String normalizedReason = requireReason(reason);
    condition.setActive(true);
    condition.setUpdatedAt(Instant.now(clock));
    ChronicCondition saved = conditionRepository.saveAndFlush(condition);

    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("from", false);
    metadata.put("to", true);
    metadata.put("affectedUsers", count);
    metadata.put("reason", normalizedReason);
    auditService.record(
        actorId,
        AdminAction.CHRONIC_CONDITION_STATUS_CHANGED,
        TARGET_TYPE,
        saved.getId(),
        saved.getCode(),
        normalizedReason,
        metadata,
        ipAddress);
    return toDetail(saved, count, null);
  }

  private ChronicCondition requireCondition(UUID id) {
    return conditionRepository
        .findById(id)
        .orElseThrow(() -> new BusinessException(ErrorCode.CHRONIC_CONDITION_NOT_FOUND));
  }

  private static String validateCode(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, Map.of("code", "must not be blank"));
    }
    String trimmed = raw.trim();
    if (!CODE_PATTERN.matcher(trimmed).matches()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("code", "must match ^[A-Z][A-Z0-9_]{1,49}$"));
    }
    return trimmed;
  }

  private static String validateName(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, Map.of("name", "must not be blank"));
    }
    String trimmed = raw.trim();
    if (trimmed.length() < 2 || trimmed.length() > 150) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("name", "size must be between 2 and 150"));
    }
    for (int i = 0; i < trimmed.length(); i++) {
      if (Character.isISOControl(trimmed.charAt(i))) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR,
            Map.of("name", "must not contain newlines or control characters"));
      }
    }
    return trimmed;
  }

  private static String normalizeDescription(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String trimmed = raw.trim();
    if (trimmed.length() > 1000) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("description", "must not exceed 1000 characters"));
    }
    return trimmed;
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

  private static AdminChronicConditionDetail toDetail(
      ChronicCondition c, long userCount, Long affectedUsers) {
    return new AdminChronicConditionDetail(
        c.getId(),
        c.getCode(),
        c.getName(),
        c.getDescription(),
        c.isActive(),
        ChronicConditionRules.hasMenuRules(c.getCode()),
        ChronicConditionRules.effectOf(c.getCode()),
        userCount,
        affectedUsers,
        c.getVersion(),
        c.getCreatedAt(),
        c.getUpdatedAt());
  }

  private static Map<String, Object> snapshot(ChronicCondition c) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("code", c.getCode());
    m.put("name", c.getName());
    m.put("description", c.getDescription());
    m.put("active", c.isActive());
    return m;
  }
}
