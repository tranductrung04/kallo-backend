package com.healthcare.kallo.model.game;

import com.healthcare.kallo.model.game.enums.StreakOverrideKind;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "streak_day_overrides")
@Getter
@Setter
public class StreakDayOverride {
  @EmbeddedId
  private StreakDayOverrideId id;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private StreakOverrideKind kind;

  @Column(name = "adjustment_id", nullable = false)
  private UUID adjustmentId;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @PrePersist
  void prePersist() {
    if (createdAt == null) {
      createdAt = Instant.now();
    }
  }

  @Override
  public boolean equals(Object other) {
    return this == other
        || (other instanceof StreakDayOverride that && id != null && id.equals(that.id));
  }

  @Override
  public int hashCode() {
    return getClass().hashCode();
  }
}
