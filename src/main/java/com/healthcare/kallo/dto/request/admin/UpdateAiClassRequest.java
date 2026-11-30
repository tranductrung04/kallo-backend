package com.healthcare.kallo.dto.request.admin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record UpdateAiClassRequest(
    @NotBlank @Size(max = 255) String label,
    UUID foodId) {}
