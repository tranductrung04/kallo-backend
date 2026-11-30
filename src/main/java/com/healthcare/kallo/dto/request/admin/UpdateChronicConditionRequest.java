package com.healthcare.kallo.dto.request.admin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = true)
public record UpdateChronicConditionRequest(
    @NotNull Integer version,
    @NotBlank @Size(max = 150) String name,
    @Size(max = 1000) String description,
    @Size(max = 500) String reason) {}
