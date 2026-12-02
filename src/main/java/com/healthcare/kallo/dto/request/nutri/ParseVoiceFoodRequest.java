package com.healthcare.kallo.dto.request.nutri;

import com.healthcare.kallo.model.food.enums.MealType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ParseVoiceFoodRequest(
    @NotBlank(message = "Transcript must not be blank")
        @Size(max = 500, message = "Transcript must not exceed 500 characters")
        String transcript,
    MealType defaultMealType) {}
