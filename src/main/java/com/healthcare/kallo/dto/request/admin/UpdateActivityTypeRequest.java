package com.healthcare.kallo.dto.request.admin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.healthcare.kallo.model.act.enums.ActivityCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public record UpdateActivityTypeRequest(
    @NotNull Integer version,
    @NotBlank @Size(max = 100) String nameVi,
    @NotNull ActivityCategory category,
    BigDecimal metLight,
    @NotNull BigDecimal metModerate,
    BigDecimal metVigorous,
    @NotNull Boolean hasDistance,
    @NotNull Integer sortOrder,
    Boolean confirmLargeChange,
    @Size(max = 500) String reason,
    String imageUrl) {
  public UpdateActivityTypeRequest {
    if (confirmLargeChange == null) confirmLargeChange = Boolean.FALSE;
  }
}
