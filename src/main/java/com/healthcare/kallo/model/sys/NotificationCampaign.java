package com.healthcare.kallo.model.sys;

import com.healthcare.kallo.model.sys.enums.NotificationCampaignStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@Entity
@Table(name = "notification_campaigns")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
public class NotificationCampaign {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "client_request_id", nullable = false, updatable = false)
  private UUID clientRequestId;

  @Column(name = "request_hash", nullable = false, length = 64)
  private String requestHash;

  @Column(name = "template_id")
  private UUID templateId;

  @Column(nullable = false, length = 150)
  private String name;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private NotificationCampaignStatus status;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "audience_filter", nullable = false, columnDefinition = "jsonb")
  private Map<String, Object> audienceFilter = new HashMap<>();

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false, columnDefinition = "jsonb")
  private Map<String, String> variables = new HashMap<>();

  @Column(name = "title_vi", nullable = false, length = 200)
  private String titleVi;

  @Column(name = "body_vi", nullable = false, length = 1000)
  private String bodyVi;

  @Column(name = "title_en", length = 200)
  private String titleEn;

  @Column(name = "body_en", length = 1000)
  private String bodyEn;

  @Column(name = "push_title_vi", length = 200)
  private String pushTitleVi;

  @Column(name = "push_body_vi", length = 1000)
  private String pushBodyVi;

  @Column(name = "push_title_en", length = 200)
  private String pushTitleEn;

  @Column(name = "push_body_en", length = 1000)
  private String pushBodyEn;

  @Column(name = "deep_link", length = 200)
  private String deepLink;

  @Column(name = "scheduled_at")
  private Instant scheduledAt;

  @Column(name = "started_at")
  private Instant startedAt;

  @Column(name = "completed_at")
  private Instant completedAt;

  @Column(name = "cancelled_at")
  private Instant cancelledAt;

  @Column(name = "cancel_reason", length = 500)
  private String cancelReason;

  @Column(length = 500)
  private String reason;

  @Column(name = "estimated_users", nullable = false)
  private int estimatedUsers;

  @Column(name = "targeted_users", nullable = false)
  private int targetedUsers;

  @Column(name = "delivered_in_app", nullable = false)
  private int deliveredInApp;

  @Column(name = "push_dispatched", nullable = false)
  private int pushDispatched;

  @Column(name = "suppressed_count", nullable = false)
  private int suppressedCount;

  @Column(name = "duplicate_count", nullable = false)
  private int duplicateCount;

  @Column(name = "failed_count", nullable = false)
  private int failedCount;

  @Column(name = "failure_summary", length = 500)
  private String failureSummary;

  @Version
  @Column(nullable = false)
  private Integer version;

  @Column(name = "created_by", nullable = false, updatable = false)
  private UUID createdBy;

  @Column(name = "updated_by", nullable = false)
  private UUID updatedBy;

  @Column(name = "cancelled_by")
  private UUID cancelledBy;

  @CreatedDate
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @LastModifiedDate
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @PrePersist
  void prePersist() {
    if (audienceFilter == null) {
      audienceFilter = new HashMap<>();
    }
    if (variables == null) {
      variables = new HashMap<>();
    }
  }

  @Override
  public boolean equals(Object other) {
    return this == other
        || (other instanceof NotificationCampaign that && id != null && id.equals(that.id));
  }

  @Override
  public int hashCode() {
    return getClass().hashCode();
  }
}
