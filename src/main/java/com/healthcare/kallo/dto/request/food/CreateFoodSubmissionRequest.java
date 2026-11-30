package com.healthcare.kallo.dto.request.food;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CreateFoodSubmissionRequest(
    @NotNull UUID foodId,
    @NotNull @AssertTrue(message = "consent must be true") Boolean consent) {}
