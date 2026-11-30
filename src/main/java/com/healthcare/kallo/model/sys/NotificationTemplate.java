package com.healthcare.kallo.model.sys;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@Entity
@Table(name = "notification_templates")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
public class NotificationTemplate {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(nullable = false, unique = true, length = 50)
  private String code;

  @Column(nullable = false, length = 100)
  private String name;

  @Column(length = 500)
  private String description;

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

  @Column(nullable = false)
  private boolean active = true;

  @Version
  @Column(nullable = false)
  private Integer version;

  @Column(name = "created_by", nullable = false, updatable = false)
  private UUID createdBy;

  @Column(name = "updated_by", nullable = false)
  private UUID updatedBy;

  @CreatedDate
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @LastModifiedDate
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Override
  public boolean equals(Object other) {
    return this == other
        || (other instanceof NotificationTemplate that && id != null && id.equals(that.id));
  }

  @Override
  public int hashCode() {
    return getClass().hashCode();
  }
}
