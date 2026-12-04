package com.healthcare.kallo.service.game;

import java.util.UUID;

public record BadgeRuleContext(
    UUID userId,
    int longestStreak,
    boolean firstLog,
    long friendsCount,
    long mealsLogged,
    long waterGoalDays,
    long calorieGoalDays,
    long workoutsLogged,
    long activeMinutesTotal,
    long weightLogsCount,
    long totalPoints,
    long mealPlansCreated) {}
