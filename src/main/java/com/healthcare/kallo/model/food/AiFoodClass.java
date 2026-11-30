package com.healthcare.kallo.model.food;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "ai_food_classes")
@Getter
@Setter
@NoArgsConstructor
public class AiFoodClass {

  @Id
  @Column(name = "class_id", nullable = false)
  private Integer classId;

  @Column(name = "label", nullable = false, length = 255)
  private String label;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @PrePersist
  @PreUpdate
  void touchUpdatedAt() {
    if (updatedAt == null) {
      updatedAt = Instant.now();
    }
  }
}
