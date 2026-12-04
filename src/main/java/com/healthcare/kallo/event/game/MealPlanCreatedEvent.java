package com.healthcare.kallo.event.game;

import java.util.UUID;

public record MealPlanCreatedEvent(UUID userId, UUID mealPlanId) {}
