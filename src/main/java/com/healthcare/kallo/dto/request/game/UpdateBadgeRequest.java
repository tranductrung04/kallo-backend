package com.healthcare.kallo.dto.request.game;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = true)
public record UpdateBadgeRequest(
    @NotNull Integer version,
    @NotBlank @Size(max = 100) String name,
    @NotBlank @Size(max = 500) String description,
    @Size(max = 200) String iconKey,
    @NotNull BadgeRuleType ruleType,
    Integer threshold,
    @NotNull @Min(0) @Max(10000) Integer points,
    @NotNull Boolean active,
    @NotNull @Min(0) @Max(9999) Integer sortOrder,
    @Size(max = 500) String reason) {}
