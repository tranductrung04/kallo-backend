package com.healthcare.kallo.dto.request.admin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = true)
public record RejectFoodSubmissionRequest(
    @NotBlank @Size(min = 5, max = 500) String reason) {}
