package com.healthcare.kallo.model.admin;

import com.healthcare.kallo.model.admin.enums.AdminAction;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.Getter;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Immutable
@Table(name = "admin_audit_logs")
@Getter
public class AdminAuditLog {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "actor_id", nullable = false, updatable = false)
  private UUID actorId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 50, updatable = false)
  private AdminAction action;

  @Column(name = "target_type", nullable = false, length = 30, updatable = false)
  private String targetType;

  @Column(name = "target_id", nullable = false, updatable = false)
  private UUID targetId;

  @Column(name = "target_key", length = 100, updatable = false)
  private String targetKey;

  @Column(length = 500, updatable = false)
  private String reason;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false, columnDefinition = "jsonb", updatable = false)
  private Map<String, Object> metadata = new HashMap<>();

  @Column(name = "ip_address", length = 45, updatable = false)
  private String ipAddress;

  @Column(name = "request_id", length = 100, updatable = false)
  private String requestId;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  protected AdminAuditLog() {}

  private AdminAuditLog(
      UUID actorId,
      AdminAction action,
      String targetType,
      UUID targetId,
      String targetKey,
      String reason,
      Map<String, Object> metadata,
      String ipAddress,
      String requestId,
      Instant createdAt) {
    this.actorId = actorId;
    this.action = action;
    this.targetType = targetType;
    this.targetId = targetId;
    this.targetKey = targetKey;
    this.reason = reason;
    this.metadata = metadata == null ? new HashMap<>() : new HashMap<>(metadata);
    this.ipAddress = ipAddress;
    this.requestId = requestId;
    this.createdAt = createdAt == null ? Instant.now() : createdAt;
  }

  public static AdminAuditLog create(
      UUID actorId,
      AdminAction action,
      String targetType,
      UUID targetId,
      String reason,
      Map<String, Object> metadata,
      String ipAddress,
      String requestId,
      Instant createdAt) {
    return create(
        actorId, action, targetType, targetId, null, reason, metadata, ipAddress, requestId, createdAt);
  }

  public static AdminAuditLog create(
      UUID actorId,
      AdminAction action,
      String targetType,
      UUID targetId,
      String targetKey,
      String reason,
      Map<String, Object> metadata,
      String ipAddress,
      String requestId,
      Instant createdAt) {
    return new AdminAuditLog(
        actorId, action, targetType, targetId, targetKey, reason, metadata, ipAddress, requestId, createdAt);
  }

  public Map<String, Object> getMetadata() {
    return metadata == null ? Map.of() : Collections.unmodifiableMap(metadata);
  }

  @PrePersist
  void onCreate() {
    if (createdAt == null) {
      createdAt = Instant.now();
    }
    if (metadata == null) {
      metadata = new HashMap<>();
    }
  }
}
