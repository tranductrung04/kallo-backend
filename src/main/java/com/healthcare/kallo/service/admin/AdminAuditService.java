package com.healthcare.kallo.service.admin;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.response.admin.AdminAuditLogResponse;
import com.healthcare.kallo.model.admin.AdminAuditLog;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.repository.admin.AdminAuditLogRepository;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminAuditService {
  private static final ZoneId ADMIN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final String MDC_REQUEST_ID = "request_id";

  private final AdminAuditLogRepository auditLogs;
  private final Clock clock;

  @Autowired
  public AdminAuditService(AdminAuditLogRepository auditLogs, Clock clock) {
    this.auditLogs = auditLogs;
    this.clock = clock;
  }

  /** Records an immutable admin audit log entry within the active transaction. */
  @Transactional
  public AdminAuditLog record(
      UUID actorId,
      AdminAction action,
      String targetType,
      UUID targetId,
      String reason,
      Map<String, Object> metadata,
      String ipAddress) {
    AdminAuditLog entry = new AdminAuditLog();
    entry.setActorId(actorId);
    entry.setAction(action);
    entry.setTargetType(targetType);
    entry.setTargetId(targetId);
    entry.setReason(truncate(reason, 500));
    entry.setMetadata(metadata == null ? new HashMap<>() : new HashMap<>(metadata));
    entry.setIpAddress(truncate(ipAddress, 45));
    entry.setRequestId(truncate(MDC.get(MDC_REQUEST_ID), 100));
    entry.setCreatedAt(Instant.now(clock));
    return auditLogs.save(entry);
  }

  /** Queries immutable audit log entries with optional filters and Vietnam-timezone date bounds. */
  @Transactional(readOnly = true)
  public PageResponse<AdminAuditLogResponse> list(
      UUID targetId,
      UUID actorId,
      AdminAction action,
      LocalDate from,
      LocalDate to,
      int page,
      int size) {
    if (page < 0 || size < 1 || size > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    if (from != null && to != null && from.isAfter(to)) {
      throw new BusinessException(ErrorCode.INVALID_TIME_RANGE);
    }
    Instant fromInstant = from == null ? null : from.atStartOfDay(ADMIN_ZONE).toInstant();
    Instant toInstant = to == null ? null : to.plusDays(1).atStartOfDay(ADMIN_ZONE).toInstant();

    Specification<AdminAuditLog> spec =
        (root, query, cb) -> {
          List<Predicate> predicates = new ArrayList<>();
          if (targetId != null) {
            predicates.add(cb.equal(root.get("targetId"), targetId));
          }
          if (actorId != null) {
            predicates.add(cb.equal(root.get("actorId"), actorId));
          }
          if (action != null) {
            predicates.add(cb.equal(root.get("action"), action));
          }
          if (fromInstant != null) {
            predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromInstant));
          }
          if (toInstant != null) {
            predicates.add(cb.lessThan(root.get("createdAt"), toInstant));
          }
          return cb.and(predicates.toArray(Predicate[]::new));
        };

    PageRequest pageable =
        PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    Page<AdminAuditLogResponse> result =
        auditLogs.findAll(spec, pageable).map(AdminAuditService::toResponse);
    return new PageResponse<>(
        result.getContent(),
        result.getNumber(),
        result.getSize(),
        result.getTotalElements(),
        result.getTotalPages());
  }

  private static AdminAuditLogResponse toResponse(AdminAuditLog log) {
    return new AdminAuditLogResponse(
        log.getId(),
        log.getActorId(),
        log.getAction(),
        log.getTargetType(),
        log.getTargetId(),
        log.getReason(),
        log.getMetadata(),
        log.getIpAddress(),
        log.getRequestId(),
        log.getCreatedAt());
  }

  private static String truncate(String value, int maxLength) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    if (trimmed.isEmpty()) {
      return null;
    }
    return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
  }
}
