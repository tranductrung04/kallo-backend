package com.healthcare.kallo.model.act;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

@Entity
@Table(name = "activity_types")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
public class ActivityType {
  @Id
  @Column(length = 40)
  private String code;

  @Column(name = "name_vi", nullable = false, length = 100)
  private String nameVi;

  @Column(nullable = false, length = 20)
  private String category;

  @Column(name = "met_light", precision = 4, scale = 1)
  private BigDecimal metLight;

  @Column(name = "met_moderate", nullable = false, precision = 4, scale = 1)
  private BigDecimal metModerate;

  @Column(name = "met_vigorous", precision = 4, scale = 1)
  private BigDecimal metVigorous;

  @Column(name = "has_distance", nullable = false)
  private boolean hasDistance;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  @Column(nullable = false)
  private boolean active;

  @Column(name = "image_url", columnDefinition = "TEXT")
  private String imageUrl;

  @Version
  @Column(name = "version", nullable = false)
  private Integer version = 0;

  @LastModifiedDate
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();

  @PrePersist
  @PreUpdate
  void ensureUpdatedAt() {
    if (updatedAt == null) {
      updatedAt = Instant.now();
    }
  }
}
