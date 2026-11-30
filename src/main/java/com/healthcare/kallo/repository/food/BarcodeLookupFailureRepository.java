package com.healthcare.kallo.repository.food;

import com.healthcare.kallo.model.food.BarcodeLookupFailure;
import com.healthcare.kallo.model.food.enums.BarcodeFailureStatus;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface BarcodeLookupFailureRepository extends JpaRepository<BarcodeLookupFailure, UUID> {

  Optional<BarcodeLookupFailure> findByBarcode(String barcode);

  Page<BarcodeLookupFailure> findByStatusOrderByMissCountDescLastSeenAtDesc(
      BarcodeFailureStatus status, Pageable pageable);

  Page<BarcodeLookupFailure> findAllByOrderByMissCountDescLastSeenAtDesc(Pageable pageable);

  @Modifying
  @Query(value = """
      INSERT INTO barcode_lookup_failures (barcode, miss_count, first_seen_at, last_seen_at, status)
      VALUES (:barcode, 1, :now, :now, 'OPEN')
      ON CONFLICT (barcode) DO UPDATE
      SET miss_count = barcode_lookup_failures.miss_count + 1,
          last_seen_at = :now
      """, nativeQuery = true)
  void upsertFailure(@Param("barcode") String barcode, @Param("now") Instant now);

  @Modifying
  @Query("""
      UPDATE BarcodeLookupFailure b
      SET b.status = com.healthcare.kallo.model.food.enums.BarcodeFailureStatus.RESOLVED,
          b.foodId = :foodId
      WHERE b.barcode = :barcode
      """)
  int resolveByBarcode(@Param("barcode") String barcode, @Param("foodId") UUID foodId);
}
