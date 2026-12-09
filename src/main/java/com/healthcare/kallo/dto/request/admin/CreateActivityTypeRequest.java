package com.healthcare.kallo.dto.request.admin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.healthcare.kallo.model.act.enums.ActivityCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CreateActivityTypeRequest(
    @NotBlank @Size(max = 40) String code,
    @NotBlank @Size(max = 100) String nameVi,
    @NotNull ActivityCategory category,
    BigDecimal metLight,
    @NotNull BigDecimal metModerate,
    BigDecimal metVigorous,
    Boolean hasDistance,
    Integer sortOrder,
    String imageUrl) {
  public CreateActivityTypeRequest {
    if (hasDistance == null) hasDistance = Boolean.FALSE;
  }
}
