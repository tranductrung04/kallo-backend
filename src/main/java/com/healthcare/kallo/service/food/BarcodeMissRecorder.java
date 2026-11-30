package com.healthcare.kallo.service.food;

import com.healthcare.kallo.model.food.BarcodeMiss;
import com.healthcare.kallo.repository.food.BarcodeLookupFailureRepository;
import com.healthcare.kallo.repository.food.BarcodeMissRepository;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BarcodeMissRecorder {

  private final BarcodeMissRepository barcodeMissRepository;
  private final BarcodeLookupFailureRepository failureRepository;

  public BarcodeMissRecorder(
      BarcodeMissRepository barcodeMissRepository,
      BarcodeLookupFailureRepository failureRepository) {
    this.barcodeMissRepository = barcodeMissRepository;
    this.failureRepository = failureRepository;
  }

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void recordNewMiss(String barcode, Instant now, Instant expiresAt) {
    BarcodeMiss miss = barcodeMissRepository.findById(barcode).orElseGet(BarcodeMiss::new);
    miss.setBarcode(barcode);
    miss.setQueriedAt(now);
    miss.setExpiresAt(expiresAt);
    barcodeMissRepository.save(miss);
    failureRepository.upsertFailure(barcode, now);
  }

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void recordActiveMissHit(String barcode, Instant now) {
    failureRepository.upsertFailure(barcode, now);
  }
}
