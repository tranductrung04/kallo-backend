package com.healthcare.kallo.dto.response.admin;

import com.healthcare.kallo.model.food.enums.BarcodeFailureStatus;
import java.time.Instant;
import java.util.UUID;

public record AdminBarcodeFailureResponse(
    UUID id,
    String barcode,
    Integer missCount,
    Instant firstSeenAt,
    Instant lastSeenAt,
    BarcodeFailureStatus status,
    UUID foodId,
    String foodName) {}
