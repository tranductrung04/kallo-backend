package com.healthcare.kallo.model.food;

import com.healthcare.kallo.model.food.enums.BarcodeFailureStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "barcode_lookup_failures")
@Getter
@Setter
@NoArgsConstructor
public class BarcodeLookupFailure {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  @Column(name = "id", nullable = false, updatable = false)
  private UUID id;

  @Column(name = "barcode", nullable = false, unique = true, length = 64)
  private String barcode;

  @Column(name = "miss_count", nullable = false)
  private Integer missCount = 1;

  @Column(name = "first_seen_at", nullable = false, updatable = false)
  private Instant firstSeenAt = Instant.now();

  @Column(name = "last_seen_at", nullable = false)
  private Instant lastSeenAt = Instant.now();

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 10)
  private BarcodeFailureStatus status = BarcodeFailureStatus.OPEN;

  @Column(name = "food_id")
  private UUID foodId;
}
