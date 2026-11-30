package com.healthcare.kallo.service.sys;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.sys.CreateNotificationTemplateRequest;
import com.healthcare.kallo.dto.request.sys.NotificationVersionedReasonRequest;
import com.healthcare.kallo.dto.request.sys.UpdateNotificationTemplateRequest;
import com.healthcare.kallo.dto.response.sys.AdminNotificationTemplateResponse;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.sys.NotificationTemplate;
import com.healthcare.kallo.repository.food.IngredientSpecifications;
import com.healthcare.kallo.repository.sys.NotificationTemplateRepository;
import com.healthcare.kallo.service.admin.AdminAuditService;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminNotificationTemplateService {
  private static final String TARGET_TYPE = "NOTIFICATION_TEMPLATE";
  private static final Set<String> ALLOWED_SORTS = Set.of("code", "name", "createdAt", "updatedAt");

  private final NotificationTemplateRepository templates;
  private final AdminAuditService auditService;

  public AdminNotificationTemplateService(
      NotificationTemplateRepository templates, AdminAuditService auditService) {
    this.templates = templates;
    this.auditService = auditService;
  }

  @Transactional(readOnly = true)
  public PageResponse<AdminNotificationTemplateResponse> list(
      String q, Boolean active, String sort, int page, int size) {
    AdminNotificationSupport.validatePage(page, size);
    if (q != null && q.trim().length() > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }

    Specification<NotificationTemplate> spec =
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
            predicates.add(cb.equal(root.get("active"), active));
          }
          return cb.and(predicates.toArray(Predicate[]::new));
        };

    Sort parsedSort =
        AdminNotificationSupport.parseSort(
            sort, ALLOWED_SORTS, "updatedAt", Sort.Direction.DESC, "code");
    Page<NotificationTemplate> result = templates.findAll(spec, PageRequest.of(page, size, parsedSort));
    return AdminNotificationSupport.toPageResponse(result.map(AdminNotificationTemplateService::toResponse));
  }

  @Transactional(readOnly = true)
  public AdminNotificationTemplateResponse getDetail(UUID id) {
    return toResponse(findTemplate(id));
  }

  @Transactional
  public AdminNotificationTemplateResponse create(
      UUID actorId, CreateNotificationTemplateRequest request, String ipAddress) {
    String code = AdminNotificationSupport.requireCode(request.code());
    String name = AdminNotificationSupport.requireSingleLine(request.name(), "name", 2, 100);
    String description =
        AdminNotificationSupport.normalizeOptionalText(request.description(), "description", 500);
    String titleVi =
        AdminNotificationSupport.requireSingleLine(request.titleVi(), "titleVi", 1, 200);
    String bodyVi = AdminNotificationSupport.requireText(request.bodyVi(), "bodyVi", 1, 1000);
    String titleEn =
        AdminNotificationSupport.normalizeOptionalSingleLine(request.titleEn(), "titleEn", 200);
    String bodyEn = AdminNotificationSupport.normalizeOptionalText(request.bodyEn(), "bodyEn", 1000);
    String pushTitleVi =
        AdminNotificationSupport.normalizeOptionalSingleLine(
            request.pushTitleVi(), "pushTitleVi", 200);
    String pushBodyVi =
        AdminNotificationSupport.normalizeOptionalText(request.pushBodyVi(), "pushBodyVi", 1000);
    String pushTitleEn =
        AdminNotificationSupport.normalizeOptionalSingleLine(
            request.pushTitleEn(), "pushTitleEn", 200);
    String pushBodyEn =
        AdminNotificationSupport.normalizeOptionalText(request.pushBodyEn(), "pushBodyEn", 1000);
    String deepLink = AdminNotificationSupport.normalizeDeepLink(request.deepLink());

    if (templates.existsByCode(code)) {
      throw new BusinessException(ErrorCode.NOTIFICATION_TEMPLATE_CODE_EXISTS);
    }

    NotificationTemplate template = new NotificationTemplate();
    template.setCode(code);
    template.setName(name);
    template.setDescription(description);
    template.setTitleVi(titleVi);
    template.setBodyVi(bodyVi);
    template.setTitleEn(titleEn);
    template.setBodyEn(bodyEn);
    template.setPushTitleVi(pushTitleVi);
    template.setPushBodyVi(pushBodyVi);
    template.setPushTitleEn(pushTitleEn);
    template.setPushBodyEn(pushBodyEn);
    template.setDeepLink(deepLink);
    template.setActive(Boolean.TRUE.equals(request.active()));
    template.setCreatedBy(actorId);
    template.setUpdatedBy(actorId);

    NotificationTemplate saved = templates.saveAndFlush(template);
    auditService.record(
        actorId,
        AdminAction.NOTIFICATION_TEMPLATE_CREATED,
        TARGET_TYPE,
        saved.getId(),
        saved.getCode(),
        null,
        snapshot(saved),
        ipAddress);
    return toResponse(saved);
  }

  @Transactional
  public AdminNotificationTemplateResponse update(
      UUID actorId, UUID id, UpdateNotificationTemplateRequest request, String ipAddress) {
    String name = AdminNotificationSupport.requireSingleLine(request.name(), "name", 2, 100);
    String description =
        AdminNotificationSupport.normalizeOptionalText(request.description(), "description", 500);
    String titleVi =
        AdminNotificationSupport.requireSingleLine(request.titleVi(), "titleVi", 1, 200);
    String bodyVi = AdminNotificationSupport.requireText(request.bodyVi(), "bodyVi", 1, 1000);
    String titleEn =
        AdminNotificationSupport.normalizeOptionalSingleLine(request.titleEn(), "titleEn", 200);
    String bodyEn = AdminNotificationSupport.normalizeOptionalText(request.bodyEn(), "bodyEn", 1000);
    String pushTitleVi =
        AdminNotificationSupport.normalizeOptionalSingleLine(
            request.pushTitleVi(), "pushTitleVi", 200);
    String pushBodyVi =
        AdminNotificationSupport.normalizeOptionalText(request.pushBodyVi(), "pushBodyVi", 1000);
    String pushTitleEn =
        AdminNotificationSupport.normalizeOptionalSingleLine(
            request.pushTitleEn(), "pushTitleEn", 200);
    String pushBodyEn =
        AdminNotificationSupport.normalizeOptionalText(request.pushBodyEn(), "pushBodyEn", 1000);
    String deepLink = AdminNotificationSupport.normalizeDeepLink(request.deepLink());
    boolean targetActive = Boolean.TRUE.equals(request.active());

    NotificationTemplate template = findTemplate(id);
    if (!Objects.equals(template.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }

    boolean contentChanged =
        !Objects.equals(template.getTitleVi(), titleVi)
            || !Objects.equals(template.getBodyVi(), bodyVi)
            || !Objects.equals(template.getTitleEn(), titleEn)
            || !Objects.equals(template.getBodyEn(), bodyEn)
            || !Objects.equals(template.getPushTitleVi(), pushTitleVi)
            || !Objects.equals(template.getPushBodyVi(), pushBodyVi)
            || !Objects.equals(template.getPushTitleEn(), pushTitleEn)
            || !Objects.equals(template.getPushBodyEn(), pushBodyEn)
            || !Objects.equals(template.getDeepLink(), deepLink);
    boolean activeChanged = template.isActive() != targetActive;
    boolean metaChanged =
        !Objects.equals(template.getName(), name)
            || !Objects.equals(template.getDescription(), description);

    if (!contentChanged && !activeChanged && !metaChanged) {
      return toResponse(template);
    }

    String reason = null;
    if (contentChanged || activeChanged) {
      reason = AdminNotificationSupport.requireReason(request.reason());
    } else if (request.reason() != null && !request.reason().isBlank()) {
      reason = request.reason().trim();
    }

    Map<String, Object> before = snapshot(template);
    template.setName(name);
    template.setDescription(description);
    template.setTitleVi(titleVi);
    template.setBodyVi(bodyVi);
    template.setTitleEn(titleEn);
    template.setBodyEn(bodyEn);
    template.setPushTitleVi(pushTitleVi);
    template.setPushBodyVi(pushBodyVi);
    template.setPushTitleEn(pushTitleEn);
    template.setPushBodyEn(pushBodyEn);
    template.setDeepLink(deepLink);
    template.setActive(targetActive);
    template.setUpdatedBy(actorId);

    NotificationTemplate saved = templates.saveAndFlush(template);
    Map<String, Object> meta = diffMetadata(before, snapshot(saved));
    AdminAction action =
        (!contentChanged && !metaChanged && activeChanged)
            ? AdminAction.NOTIFICATION_TEMPLATE_STATUS_CHANGED
            : AdminAction.NOTIFICATION_TEMPLATE_UPDATED;
    auditService.record(
        actorId,
        action,
        TARGET_TYPE,
        saved.getId(),
        saved.getCode(),
        reason,
        meta,
        ipAddress);
    return toResponse(saved);
  }

  @Transactional
  public AdminNotificationTemplateResponse activate(
      UUID actorId, UUID id, NotificationVersionedReasonRequest request, String ipAddress) {
    return changeStatus(actorId, id, request, true, ipAddress);
  }

  @Transactional
  public AdminNotificationTemplateResponse deactivate(
      UUID actorId, UUID id, NotificationVersionedReasonRequest request, String ipAddress) {
    return changeStatus(actorId, id, request, false, ipAddress);
  }

  private AdminNotificationTemplateResponse changeStatus(
      UUID actorId,
      UUID id,
      NotificationVersionedReasonRequest request,
      boolean targetActive,
      String ipAddress) {
    NotificationTemplate template = findTemplate(id);
    if (!Objects.equals(template.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }
    if (template.isActive() == targetActive) {
      return toResponse(template);
    }
    String reason = AdminNotificationSupport.requireReason(request.reason());
    boolean beforeActive = template.isActive();
    template.setActive(targetActive);
    template.setUpdatedBy(actorId);
    NotificationTemplate saved = templates.saveAndFlush(template);

    auditService.record(
        actorId,
        AdminAction.NOTIFICATION_TEMPLATE_STATUS_CHANGED,
        TARGET_TYPE,
        saved.getId(),
        saved.getCode(),
        reason,
        Map.of("before", Map.of("active", beforeActive), "after", Map.of("active", targetActive)),
        ipAddress);
    return toResponse(saved);
  }

  public NotificationTemplate findTemplate(UUID id) {
    return templates
        .findById(id)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOTIFICATION_TEMPLATE_NOT_FOUND));
  }

  private static AdminNotificationTemplateResponse toResponse(NotificationTemplate t) {
    return new AdminNotificationTemplateResponse(
        t.getId(),
        t.getCode(),
        t.getName(),
        t.getDescription(),
        t.getTitleVi(),
        t.getBodyVi(),
        t.getTitleEn(),
        t.getBodyEn(),
        t.getPushTitleVi(),
        t.getPushBodyVi(),
        t.getPushTitleEn(),
        t.getPushBodyEn(),
        t.getDeepLink(),
        t.isActive(),
        t.getVersion(),
        t.getCreatedBy(),
        t.getUpdatedBy(),
        t.getCreatedAt(),
        t.getUpdatedAt());
  }

  private static Map<String, Object> snapshot(NotificationTemplate t) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("code", t.getCode());
    m.put("name", t.getName());
    m.put("description", t.getDescription());
    m.put("titleVi", t.getTitleVi());
    m.put("bodyVi", t.getBodyVi());
    m.put("titleEn", t.getTitleEn());
    m.put("bodyEn", t.getBodyEn());
    m.put("pushTitleVi", t.getPushTitleVi());
    m.put("pushBodyVi", t.getPushBodyVi());
    m.put("pushTitleEn", t.getPushTitleEn());
    m.put("pushBodyEn", t.getPushBodyEn());
    m.put("deepLink", t.getDeepLink());
    m.put("active", t.isActive());
    return m;
  }

  private static Map<String, Object> diffMetadata(
      Map<String, Object> before, Map<String, Object> after) {
    Map<String, Object> changedBefore = new LinkedHashMap<>();
    Map<String, Object> changedAfter = new LinkedHashMap<>();
    for (String key : after.keySet()) {
      Object bVal = before.get(key);
      Object aVal = after.get(key);
      if (!Objects.equals(bVal, aVal)) {
        changedBefore.put(key, bVal);
        changedAfter.put(key, aVal);
      }
    }
    return Map.of("before", changedBefore, "after", changedAfter);
  }
}
