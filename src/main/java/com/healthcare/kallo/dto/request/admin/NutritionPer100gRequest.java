package com.healthcare.kallo.dto.request.admin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public record NutritionPer100gRequest(
    @NotNull @DecimalMin("0.0") @DecimalMax("950.0") BigDecimal calories,
    @NotNull @DecimalMin("0.0") @DecimalMax("105.0") BigDecimal protein,
    @NotNull @DecimalMin("0.0") @DecimalMax("105.0") BigDecimal carbs,
    @NotNull @DecimalMin("0.0") @DecimalMax("105.0") BigDecimal fat,
    @DecimalMin("0.0") @DecimalMax("105.0") BigDecimal sugar,
    @DecimalMin("0.0") @DecimalMax("105.0") BigDecimal fiber) {
  public NutritionPer100gRequest {
    if (sugar == null) sugar = BigDecimal.ZERO;
    if (fiber == null) fiber = BigDecimal.ZERO;
  }
}
