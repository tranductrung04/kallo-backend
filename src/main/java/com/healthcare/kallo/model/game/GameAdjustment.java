package com.healthcare.kallo.model.game;

import com.healthcare.kallo.model.game.enums.GameAdjustmentKind;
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
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "game_adjustments")
@Getter
@Setter
public class GameAdjustment {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "user_id", nullable = false, updatable = false)
  private UUID userId;

  @Column(name = "actor_id", nullable = false, updatable = false)
  private UUID actorId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20, updatable = false)
  private GameAdjustmentKind kind;

  @Column(name = "points_delta", updatable = false)
  private Integer pointsDelta;

  @Column(name = "date_from", updatable = false)
  private LocalDate dateFrom;

  @Column(name = "date_to", updatable = false)
  private LocalDate dateTo;

  @Column(name = "reset_longest", nullable = false, updatable = false)
  private boolean resetLongest;

  @Column(nullable = false, length = 500, updatable = false)
  private String reason;

  @Column(name = "client_request_id", nullable = false, updatable = false)
  private UUID clientRequestId;

  @Column(name = "request_hash", nullable = false, length = 64, updatable = false)
  private String requestHash;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "before_state", nullable = false, columnDefinition = "jsonb", updatable = false)
  private Map<String, Object> beforeState = new HashMap<>();

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "after_state", nullable = false, columnDefinition = "jsonb")
  private Map<String, Object> afterState = new HashMap<>();

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @PrePersist
  void prePersist() {
    if (createdAt == null) {
      createdAt = Instant.now();
    }
    if (beforeState == null) {
      beforeState = new HashMap<>();
    }
    if (afterState == null) {
      afterState = new HashMap<>();
    }
  }

  @Override
  public boolean equals(Object other) {
    return this == other || (other instanceof GameAdjustment that && id != null && id.equals(that.id));
  }

  @Override
  public int hashCode() {
    return getClass().hashCode();
  }
}
