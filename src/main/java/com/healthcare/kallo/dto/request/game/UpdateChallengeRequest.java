package com.healthcare.kallo.dto.request.game;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.healthcare.kallo.model.game.enums.ChallengeMetric;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record UpdateChallengeRequest(
    @NotNull Integer version,
    @NotBlank @Size(max = 150) String title,
    @NotBlank @Size(max = 1000) String description,
    @NotNull ChallengeMetric metric,
    @NotNull @Positive Integer targetValue,
    @NotNull LocalDate startDate,
    @NotNull LocalDate endDate,
    @NotNull @Min(0) @Max(10000) Integer pointsReward,
    UUID badgeId,
    @NotNull Boolean active,
    @Size(max = 500) String reason) {}
