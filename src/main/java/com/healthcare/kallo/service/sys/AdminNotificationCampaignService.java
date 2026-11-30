package com.healthcare.kallo.service.sys;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.config.AdminNotificationProperties;
import com.healthcare.kallo.dto.request.sys.CreateNotificationCampaignRequest;
import com.healthcare.kallo.dto.request.sys.NotificationAudienceFilterRequest;
import com.healthcare.kallo.dto.request.sys.NotificationVersionedReasonRequest;
import com.healthcare.kallo.dto.request.sys.ScheduleNotificationCampaignRequest;
import com.healthcare.kallo.dto.request.sys.SendNotificationCampaignRequest;
import com.healthcare.kallo.dto.request.sys.UpdateNotificationCampaignRequest;
import com.healthcare.kallo.dto.response.sys.AdminNotificationCampaignResponse;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.sys.NotificationCampaign;
import com.healthcare.kallo.model.sys.NotificationTemplate;
import com.healthcare.kallo.model.sys.enums.CampaignSendMode;
import com.healthcare.kallo.model.sys.enums.NotificationCampaignStatus;
import com.healthcare.kallo.repository.food.IngredientSpecifications;
import com.healthcare.kallo.repository.sys.NotificationCampaignRepository;
import com.healthcare.kallo.repository.sys.NotificationRepository;
import com.healthcare.kallo.service.admin.AdminAuditService;
import com.healthcare.kallo.service.sys.AdminNotificationSupport.NormalizedAudience;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class AdminNotificationCampaignService {
  private static final String TARGET_TYPE = "NOTIFICATION_CAMPAIGN";
  private static final Set<String> ALLOWED_SORTS =
      Set.of("createdAt", "scheduledAt", "completedAt", "name");

  private final NotificationCampaignRepository campaigns;
  private final NotificationRepository notifications;
  private final AdminNotificationTemplateService templateService;
  private final AdminNotificationAudienceService audienceService;
  private final NotificationCampaignDispatcher dispatcher;
  private final AdminAuditService auditService;
  private final AdminNotificationProperties adminProperties;
  private final Clock clock;

  public AdminNotificationCampaignService(
      NotificationCampaignRepository campaigns,
      NotificationRepository notifications,
      AdminNotificationTemplateService templateService,
      AdminNotificationAudienceService audienceService,
      NotificationCampaignDispatcher dispatcher,
      AdminAuditService auditService,
      AdminNotificationProperties adminProperties,
      Clock clock) {
    this.campaigns = campaigns;
    this.notifications = notifications;
    this.templateService = templateService;
    this.audienceService = audienceService;
    this.dispatcher = dispatcher;
    this.auditService = auditService;
    this.adminProperties = adminProperties;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public PageResponse<AdminNotificationCampaignResponse> list(
      String q,
      NotificationCampaignStatus status,
      UUID templateId,
      LocalDate from,
      LocalDate to,
      String sort,
      int page,
      int size) {
    AdminNotificationSupport.validatePage(page, size);
    if (q != null && q.trim().length() > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    if (from != null && to != null && from.isAfter(to)) {
      throw new BusinessException(ErrorCode.INVALID_TIME_RANGE);
    }

    Instant fromInstant =
        from == null ? null : from.atStartOfDay(AdminNotificationSupport.ADMIN_ZONE).toInstant();
    Instant toInstant =
        to == null
            ? null
            : to.plusDays(1).atStartOfDay(AdminNotificationSupport.ADMIN_ZONE).toInstant();

    Specification<NotificationCampaign> spec =
        (root, query, cb) -> {
          List<Predicate> predicates = new ArrayList<>();
          if (q != null && !q.isBlank()) {
            String pattern =
                "%" + IngredientSpecifications.escapeLike(q.trim().toLowerCase(Locale.ROOT)) + "%";
            predicates.add(
                cb.or(
                    cb.like(cb.lower(root.get("name")), pattern, '\\'),
                    cb.like(cb.lower(root.get("titleVi")), pattern, '\\')));
          }
          if (status != null) {
            predicates.add(cb.equal(root.get("status"), status));
          }
          if (templateId != null) {
            predicates.add(cb.equal(root.get("templateId"), templateId));
          }
          if (fromInstant != null) {
            predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromInstant));
          }
          if (toInstant != null) {
            predicates.add(cb.lessThan(root.get("createdAt"), toInstant));
          }
          return cb.and(predicates.toArray(Predicate[]::new));
        };

    Sort parsedSort =
        AdminNotificationSupport.parseSort(
            sort, ALLOWED_SORTS, "createdAt", Sort.Direction.DESC, "id");
    Page<NotificationCampaign> result =
        campaigns.findAll(spec, PageRequest.of(page, size, parsedSort));
    return AdminNotificationSupport.toPageResponse(
        result.map(c -> toResponse(c, null, null, null, false)));
  }

  @Transactional(readOnly = true)
  public AdminNotificationCampaignResponse getDetail(UUID id) {
    NotificationCampaign campaign = findCampaign(id);
    return toDetailResponse(campaign, false);
  }

  @Transactional
  public AdminNotificationCampaignResponse create(
      UUID actorId, CreateNotificationCampaignRequest request, String ipAddress) {
    if (request.mode() == CampaignSendMode.SEND_NOW
        || request.mode() == CampaignSendMode.SCHEDULE) {
      requireBroadcastEnabled();
    }

    String name = AdminNotificationSupport.requireSingleLine(request.name(), "name", 2, 150);
    AdminNotificationSupport.validateVariables(request.variables());
    Map<String, String> variables =
        request.variables() == null ? Map.of() : Map.copyOf(request.variables());
    NormalizedAudience audience = AdminNotificationSupport.normalizeAudience(request.audience());

    NotificationTemplate template = resolveActiveTemplate(request.templateId());
    ResolvedContent content =
        resolveContent(
            template,
            request.titleVi(),
            request.bodyVi(),
            request.titleEn(),
            request.bodyEn(),
            request.pushTitleVi(),
            request.pushBodyVi(),
            request.pushTitleEn(),
            request.pushBodyEn(),
            request.deepLink());

    String reason = null;
    if (request.mode() != CampaignSendMode.DRAFT) {
      reason = AdminNotificationSupport.requireReason(request.reason());
    } else if (request.reason() != null && !request.reason().isBlank()) {
      reason = request.reason().trim();
    }

    Instant now = Instant.now(clock);
    if (request.mode() == CampaignSendMode.SCHEDULE) {
      if (request.scheduledAt() == null || !request.scheduledAt().isAfter(now)) {
        throw new BusinessException(ErrorCode.INVALID_SCHEDULE_TIME);
      }
    }

    String requestHash =
        hashCampaignRequest(
            request.mode().name(),
            name,
            request.templateId(),
            audience,
            variables,
            content,
            request.scheduledAt(),
            reason);
    Optional<NotificationCampaign> existingOpt =
        campaigns.findByCreatedByAndClientRequestId(actorId, request.clientRequestId());
    if (existingOpt.isPresent()) {
      NotificationCampaign existing = existingOpt.get();
      if (!Objects.equals(existing.getRequestHash(), requestHash)) {
        throw new BusinessException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
      }
      return toDetailResponse(existing, true);
    }

    int estimatedUsers =
        (int) Math.min(Integer.MAX_VALUE, audienceService.countMatchingUsers(audience));
    if (request.mode() == CampaignSendMode.SEND_NOW
        && estimatedUsers >= adminProperties.largeAudienceConfirmationThreshold()
        && !Boolean.TRUE.equals(request.confirmLargeAudience())) {
      throw new BusinessException(
          ErrorCode.CAMPAIGN_NEEDS_CONFIRMATION,
          Map.of(
              "estimatedUsers", estimatedUsers,
              "threshold", adminProperties.largeAudienceConfirmationThreshold()));
    }

    NotificationCampaign campaign = new NotificationCampaign();
    campaign.setClientRequestId(request.clientRequestId());
    campaign.setRequestHash(requestHash);
    campaign.setTemplateId(request.templateId());
    campaign.setName(name);
    campaign.setAudienceFilter(AdminNotificationSupport.toAudienceMap(audience));
    campaign.setVariables(new LinkedHashMap<>(variables));
    campaign.setTitleVi(content.titleVi());
    campaign.setBodyVi(content.bodyVi());
    campaign.setTitleEn(content.titleEn());
    campaign.setBodyEn(content.bodyEn());
    campaign.setPushTitleVi(content.pushTitleVi());
    campaign.setPushBodyVi(content.pushBodyVi());
    campaign.setPushTitleEn(content.pushTitleEn());
    campaign.setPushBodyEn(content.pushBodyEn());
    campaign.setDeepLink(content.deepLink());
    campaign.setEstimatedUsers(estimatedUsers);
    campaign.setReason(reason);
    campaign.setCreatedBy(actorId);
    campaign.setUpdatedBy(actorId);

    AdminAction action;
    if (request.mode() == CampaignSendMode.DRAFT) {
      campaign.setStatus(NotificationCampaignStatus.DRAFT);
      action = AdminAction.NOTIFICATION_CAMPAIGN_CREATED;
    } else if (request.mode() == CampaignSendMode.SCHEDULE) {
      campaign.setStatus(NotificationCampaignStatus.SCHEDULED);
      campaign.setScheduledAt(request.scheduledAt());
      action = AdminAction.NOTIFICATION_CAMPAIGN_SCHEDULED;
    } else {
      campaign.setStatus(NotificationCampaignStatus.PROCESSING);
      campaign.setStartedAt(now);
      action = AdminAction.NOTIFICATION_CAMPAIGN_SENT;
    }

    NotificationCampaign saved = campaigns.saveAndFlush(campaign);

    Map<String, Object> auditMeta = new LinkedHashMap<>();
    auditMeta.put("campaignId", saved.getId().toString());
    auditMeta.put("status", saved.getStatus().name());
    auditMeta.put("audience", saved.getAudienceFilter());
    auditMeta.put("estimatedUsers", estimatedUsers);
    if (saved.getScheduledAt() != null) {
      auditMeta.put("scheduledAt", saved.getScheduledAt().toString());
    }
    auditService.record(
        actorId, action, TARGET_TYPE, saved.getId(), null, reason, auditMeta, ipAddress);

    if (request.mode() == CampaignSendMode.SEND_NOW) {
      UUID campaignId = saved.getId();
      afterCommit(() -> dispatcher.processClaimedAsync(campaignId));
    }

    return toDetailResponse(saved, false);
  }

  @Transactional
  public AdminNotificationCampaignResponse update(
      UUID actorId, UUID id, UpdateNotificationCampaignRequest request, String ipAddress) {
    NotificationCampaign campaign = findCampaign(id);
    if (!Objects.equals(campaign.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }
    if (campaign.getStatus() != NotificationCampaignStatus.DRAFT
        && campaign.getStatus() != NotificationCampaignStatus.SCHEDULED) {
      throw new BusinessException(ErrorCode.CAMPAIGN_NOT_EDITABLE);
    }

    String name = AdminNotificationSupport.requireSingleLine(request.name(), "name", 2, 150);
    AdminNotificationSupport.validateVariables(request.variables());
    Map<String, String> variables =
        request.variables() == null ? Map.of() : Map.copyOf(request.variables());
    NormalizedAudience audience = AdminNotificationSupport.normalizeAudience(request.audience());

    NotificationTemplate template =
        Objects.equals(campaign.getTemplateId(), request.templateId())
            ? (request.templateId() == null ? null : templateService.findTemplate(request.templateId()))
            : resolveActiveTemplate(request.templateId());

    ResolvedContent content =
        resolveContent(
            template,
            request.titleVi(),
            request.bodyVi(),
            request.titleEn(),
            request.bodyEn(),
            request.pushTitleVi(),
            request.pushBodyVi(),
            request.pushTitleEn(),
            request.pushBodyEn(),
            request.deepLink());

    Instant targetScheduledAt = campaign.getScheduledAt();
    if (campaign.getStatus() == NotificationCampaignStatus.SCHEDULED) {
      if (request.scheduledAt() != null) {
        if (!request.scheduledAt().isAfter(Instant.now(clock))) {
          throw new BusinessException(ErrorCode.INVALID_SCHEDULE_TIME);
        }
        targetScheduledAt = request.scheduledAt();
      }
    } else if (request.scheduledAt() != null) {
      if (!request.scheduledAt().isAfter(Instant.now(clock))) {
        throw new BusinessException(ErrorCode.INVALID_SCHEDULE_TIME);
      }
      targetScheduledAt = request.scheduledAt();
    }

    Map<String, Object> targetAudienceMap = AdminNotificationSupport.toAudienceMap(audience);
    boolean changed =
        !Objects.equals(campaign.getName(), name)
            || !Objects.equals(campaign.getTemplateId(), request.templateId())
            || !Objects.equals(campaign.getAudienceFilter(), targetAudienceMap)
            || !Objects.equals(campaign.getVariables(), variables)
            || !Objects.equals(campaign.getTitleVi(), content.titleVi())
            || !Objects.equals(campaign.getBodyVi(), content.bodyVi())
            || !Objects.equals(campaign.getTitleEn(), content.titleEn())
            || !Objects.equals(campaign.getBodyEn(), content.bodyEn())
            || !Objects.equals(campaign.getPushTitleVi(), content.pushTitleVi())
            || !Objects.equals(campaign.getPushBodyVi(), content.pushBodyVi())
            || !Objects.equals(campaign.getPushTitleEn(), content.pushTitleEn())
            || !Objects.equals(campaign.getPushBodyEn(), content.pushBodyEn())
            || !Objects.equals(campaign.getDeepLink(), content.deepLink())
            || !Objects.equals(campaign.getScheduledAt(), targetScheduledAt);

    if (!changed) {
      return toDetailResponse(campaign, false);
    }

    String reason =
        campaign.getStatus() == NotificationCampaignStatus.SCHEDULED
            ? AdminNotificationSupport.requireReason(request.reason())
            : (request.reason() != null && !request.reason().isBlank()
                ? request.reason().trim()
                : null);

    int estimatedUsers =
        (int) Math.min(Integer.MAX_VALUE, audienceService.countMatchingUsers(audience));

    Map<String, Object> beforeMeta =
        Map.of(
            "name", campaign.getName(),
            "audience", campaign.getAudienceFilter(),
            "titleVi", campaign.getTitleVi());

    campaign.setName(name);
    campaign.setTemplateId(request.templateId());
    campaign.setAudienceFilter(targetAudienceMap);
    campaign.setVariables(new LinkedHashMap<>(variables));
    campaign.setTitleVi(content.titleVi());
    campaign.setBodyVi(content.bodyVi());
    campaign.setTitleEn(content.titleEn());
    campaign.setBodyEn(content.bodyEn());
    campaign.setPushTitleVi(content.pushTitleVi());
    campaign.setPushBodyVi(content.pushBodyVi());
    campaign.setPushTitleEn(content.pushTitleEn());
    campaign.setPushBodyEn(content.pushBodyEn());
    campaign.setDeepLink(content.deepLink());
    campaign.setScheduledAt(targetScheduledAt);
    campaign.setEstimatedUsers(estimatedUsers);
    if (reason != null) {
      campaign.setReason(reason);
    }
    campaign.setUpdatedBy(actorId);

    NotificationCampaign saved = campaigns.saveAndFlush(campaign);

    Map<String, Object> afterMeta =
        Map.of(
            "name", saved.getName(),
            "audience", saved.getAudienceFilter(),
            "titleVi", saved.getTitleVi());
    auditService.record(
        actorId,
        AdminAction.NOTIFICATION_CAMPAIGN_UPDATED,
        TARGET_TYPE,
        saved.getId(),
        null,
        reason,
        Map.of("before", beforeMeta, "after", afterMeta, "estimatedUsers", estimatedUsers),
        ipAddress);
    return toDetailResponse(saved, false);
  }

  @Transactional
  public AdminNotificationCampaignResponse schedule(
      UUID actorId, UUID id, ScheduleNotificationCampaignRequest request, String ipAddress) {
    requireBroadcastEnabled();
    NotificationCampaign campaign = findCampaign(id);
    if (!Objects.equals(campaign.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }
    if (campaign.getStatus() != NotificationCampaignStatus.DRAFT
        && campaign.getStatus() != NotificationCampaignStatus.SCHEDULED) {
      throw new BusinessException(ErrorCode.CAMPAIGN_NOT_EDITABLE);
    }
    Instant now = Instant.now(clock);
    if (!request.scheduledAt().isAfter(now)) {
      throw new BusinessException(ErrorCode.INVALID_SCHEDULE_TIME);
    }
    String reason = AdminNotificationSupport.requireReason(request.reason());

    Instant previousSchedule = campaign.getScheduledAt();
    NotificationCampaignStatus previousStatus = campaign.getStatus();
    campaign.setStatus(NotificationCampaignStatus.SCHEDULED);
    campaign.setScheduledAt(request.scheduledAt());
    campaign.setReason(reason);
    campaign.setUpdatedBy(actorId);

    NotificationCampaign saved = campaigns.saveAndFlush(campaign);

    Map<String, Object> meta = new LinkedHashMap<>();
    meta.put("previousStatus", previousStatus.name());
    meta.put("previousScheduledAt", previousSchedule == null ? null : previousSchedule.toString());
    meta.put("scheduledAt", saved.getScheduledAt().toString());
    auditService.record(
        actorId,
        AdminAction.NOTIFICATION_CAMPAIGN_SCHEDULED,
        TARGET_TYPE,
        saved.getId(),
        null,
        reason,
        meta,
        ipAddress);
    return toDetailResponse(saved, false);
  }

  @Transactional
  public AdminNotificationCampaignResponse sendNow(
      UUID actorId, UUID id, SendNotificationCampaignRequest request, String ipAddress) {
    requireBroadcastEnabled();
    NotificationCampaign campaign = findCampaign(id);
    if (!Objects.equals(campaign.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }
    if (campaign.getStatus() != NotificationCampaignStatus.DRAFT
        && campaign.getStatus() != NotificationCampaignStatus.SCHEDULED) {
      throw new BusinessException(ErrorCode.CAMPAIGN_NOT_SENDABLE);
    }
    String reason = AdminNotificationSupport.requireReason(request.reason());

    NormalizedAudience audience =
        AdminNotificationSupport.fromAudienceMap(campaign.getAudienceFilter());
    int estimatedUsers =
        (int) Math.min(Integer.MAX_VALUE, audienceService.countMatchingUsers(audience));
    if (estimatedUsers >= adminProperties.largeAudienceConfirmationThreshold()
        && !Boolean.TRUE.equals(request.confirmLargeAudience())) {
      throw new BusinessException(
          ErrorCode.CAMPAIGN_NEEDS_CONFIRMATION,
          Map.of(
              "estimatedUsers", estimatedUsers,
              "threshold", adminProperties.largeAudienceConfirmationThreshold()));
    }

    NotificationCampaignStatus previousStatus = campaign.getStatus();
    campaign.setEstimatedUsers(estimatedUsers);
    campaign.setStatus(NotificationCampaignStatus.PROCESSING);
    campaign.setStartedAt(Instant.now(clock));
    campaign.setReason(reason);
    campaign.setUpdatedBy(actorId);

    NotificationCampaign saved = campaigns.saveAndFlush(campaign);
    auditService.record(
        actorId,
        AdminAction.NOTIFICATION_CAMPAIGN_SENT,
        TARGET_TYPE,
        saved.getId(),
        null,
        reason,
        Map.of(
            "previousStatus", previousStatus.name(),
            "audience", saved.getAudienceFilter(),
            "estimatedUsers", estimatedUsers),
        ipAddress);

    UUID campaignId = saved.getId();
    afterCommit(() -> dispatcher.processClaimedAsync(campaignId));
    return toDetailResponse(saved, false);
  }

  @Transactional
  public AdminNotificationCampaignResponse cancel(
      UUID actorId, UUID id, NotificationVersionedReasonRequest request, String ipAddress) {
    NotificationCampaign campaign = findCampaign(id);
    if (!Objects.equals(campaign.getVersion(), request.version())) {
      throw new BusinessException(ErrorCode.VERSION_CONFLICT);
    }
    if (campaign.getStatus() != NotificationCampaignStatus.DRAFT
        && campaign.getStatus() != NotificationCampaignStatus.SCHEDULED) {
      throw new BusinessException(ErrorCode.CAMPAIGN_NOT_CANCELLABLE);
    }
    String reason = AdminNotificationSupport.requireReason(request.reason());

    NotificationCampaignStatus previousStatus = campaign.getStatus();
    campaign.setStatus(NotificationCampaignStatus.CANCELLED);
    campaign.setCancelledAt(Instant.now(clock));
    campaign.setCancelledBy(actorId);
    campaign.setCancelReason(reason);
    campaign.setUpdatedBy(actorId);

    NotificationCampaign saved = campaigns.saveAndFlush(campaign);
    auditService.record(
        actorId,
        AdminAction.NOTIFICATION_CAMPAIGN_CANCELLED,
        TARGET_TYPE,
        saved.getId(),
        null,
        reason,
        Map.of("previousStatus", previousStatus.name()),
        ipAddress);
    return toDetailResponse(saved, false);
  }

  private void requireBroadcastEnabled() {
    if (!adminProperties.broadcastEnabled()) {
      throw new BusinessException(ErrorCode.ADMIN_BROADCAST_DISABLED);
    }
  }

  private NotificationCampaign findCampaign(UUID id) {
    return campaigns
        .findById(id)
        .orElseThrow(() -> new BusinessException(ErrorCode.NOTIFICATION_CAMPAIGN_NOT_FOUND));
  }

  private NotificationTemplate resolveActiveTemplate(UUID templateId) {
    if (templateId == null) {
      return null;
    }
    NotificationTemplate template = templateService.findTemplate(templateId);
    if (!template.isActive()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          Map.of("templateId", "referenced notification template is inactive"));
    }
    return template;
  }

  private static ResolvedContent resolveContent(
      NotificationTemplate template,
      String rawTitleVi,
      String rawBodyVi,
      String rawTitleEn,
      String rawBodyEn,
      String rawPushTitleVi,
      String rawPushBodyVi,
      String rawPushTitleEn,
      String rawPushBodyEn,
      String rawDeepLink) {
    String titleVi =
        notBlank(rawTitleVi)
            ? AdminNotificationSupport.requireSingleLine(rawTitleVi, "titleVi", 1, 200)
            : (template != null
                ? template.getTitleVi()
                : AdminNotificationSupport.requireSingleLine(rawTitleVi, "titleVi", 1, 200));
    String bodyVi =
        notBlank(rawBodyVi)
            ? AdminNotificationSupport.requireText(rawBodyVi, "bodyVi", 1, 1000)
            : (template != null
                ? template.getBodyVi()
                : AdminNotificationSupport.requireText(rawBodyVi, "bodyVi", 1, 1000));
    String titleEn =
        notBlank(rawTitleEn)
            ? AdminNotificationSupport.normalizeOptionalSingleLine(rawTitleEn, "titleEn", 200)
            : (template != null ? template.getTitleEn() : null);
    String bodyEn =
        notBlank(rawBodyEn)
            ? AdminNotificationSupport.normalizeOptionalText(rawBodyEn, "bodyEn", 1000)
            : (template != null ? template.getBodyEn() : null);
    String pushTitleVi =
        notBlank(rawPushTitleVi)
            ? AdminNotificationSupport.normalizeOptionalSingleLine(
                rawPushTitleVi, "pushTitleVi", 200)
            : (template != null ? template.getPushTitleVi() : null);
    String pushBodyVi =
        notBlank(rawPushBodyVi)
            ? AdminNotificationSupport.normalizeOptionalText(rawPushBodyVi, "pushBodyVi", 1000)
            : (template != null ? template.getPushBodyVi() : null);
    String pushTitleEn =
        notBlank(rawPushTitleEn)
            ? AdminNotificationSupport.normalizeOptionalSingleLine(
                rawPushTitleEn, "pushTitleEn", 200)
            : (template != null ? template.getPushTitleEn() : null);
    String pushBodyEn =
        notBlank(rawPushBodyEn)
            ? AdminNotificationSupport.normalizeOptionalText(rawPushBodyEn, "pushBodyEn", 1000)
            : (template != null ? template.getPushBodyEn() : null);
    String deepLink =
        notBlank(rawDeepLink)
            ? AdminNotificationSupport.normalizeDeepLink(rawDeepLink)
            : (template != null ? template.getDeepLink() : null);
    return new ResolvedContent(
        titleVi, bodyVi, titleEn, bodyEn, pushTitleVi, pushBodyVi, pushTitleEn, pushBodyEn,
        deepLink);
  }

  private AdminNotificationCampaignResponse toDetailResponse(
      NotificationCampaign c, boolean replayed) {
    long pushedCount = 0L;
    long readCount = 0L;
    long deletedCount = 0L;
    List<Object[]> rows = notifications.summarizeCampaignDelivery("campaign:" + c.getId());
    if (!rows.isEmpty()) {
      Object[] row = rows.get(0);
      pushedCount = row[1] == null ? 0L : ((Number) row[1]).longValue();
      readCount = row[2] == null ? 0L : ((Number) row[2]).longValue();
      deletedCount = row[3] == null ? 0L : ((Number) row[3]).longValue();
    }
    return toResponse(c, pushedCount, readCount, deletedCount, replayed);
  }

  private static AdminNotificationCampaignResponse toResponse(
      NotificationCampaign c,
      Long livePushedCount,
      Long liveReadCount,
      Long liveDeletedCount,
      boolean replayed) {
    return new AdminNotificationCampaignResponse(
        c.getId(),
        c.getClientRequestId(),
        c.getTemplateId(),
        c.getName(),
        c.getStatus(),
        c.getAudienceFilter(),
        c.getVariables(),
        c.getTitleVi(),
        c.getBodyVi(),
        c.getTitleEn(),
        c.getBodyEn(),
        c.getPushTitleVi(),
        c.getPushBodyVi(),
        c.getPushTitleEn(),
        c.getPushBodyEn(),
        c.getDeepLink(),
        c.getScheduledAt(),
        c.getStartedAt(),
        c.getCompletedAt(),
        c.getCancelledAt(),
        c.getCancelReason(),
        c.getReason(),
        c.getEstimatedUsers(),
        c.getTargetedUsers(),
        c.getDeliveredInApp(),
        c.getPushDispatched(),
        c.getSuppressedCount(),
        c.getDuplicateCount(),
        c.getFailedCount(),
        c.getFailureSummary(),
        livePushedCount,
        liveReadCount,
        liveDeletedCount,
        replayed,
        c.getVersion(),
        c.getCreatedBy(),
        c.getUpdatedBy(),
        c.getCancelledBy(),
        c.getCreatedAt(),
        c.getUpdatedAt());
  }

  private static String hashCampaignRequest(
      String mode,
      String name,
      UUID templateId,
      NormalizedAudience audience,
      Map<String, String> variables,
      ResolvedContent content,
      Instant scheduledAt,
      String reason) {
    String canonical =
        String.join(
            "|",
            mode,
            name,
            String.valueOf(templateId),
            audience.platforms().toString(),
            audience.appVersions().toString(),
            audience.goals().toString(),
            new java.util.TreeMap<>(variables).toString(),
            content.titleVi(),
            content.bodyVi(),
            String.valueOf(content.titleEn()),
            String.valueOf(content.bodyEn()),
            String.valueOf(content.pushTitleVi()),
            String.valueOf(content.pushBodyVi()),
            String.valueOf(content.pushTitleEn()),
            String.valueOf(content.pushBodyEn()),
            String.valueOf(content.deepLink()),
            String.valueOf(scheduledAt),
            String.valueOf(reason));
    return AdminNotificationSupport.sha256(canonical);
  }

  private static void afterCommit(Runnable action) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      action.run();
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            action.run();
          }
        });
  }

  private static boolean notBlank(String value) {
    return value != null && !value.isBlank();
  }

  private record ResolvedContent(
      String titleVi,
      String bodyVi,
      String titleEn,
      String bodyEn,
      String pushTitleVi,
      String pushBodyVi,
      String pushTitleEn,
      String pushBodyEn,
      String deepLink) {}
}
