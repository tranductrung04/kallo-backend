package com.healthcare.kallo.dto.request.admin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.healthcare.kallo.model.food.enums.BarcodeFailureStatus;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record UpdateBarcodeFailureRequest(
    @NotNull BarcodeFailureStatus status,
    UUID foodId) {}
