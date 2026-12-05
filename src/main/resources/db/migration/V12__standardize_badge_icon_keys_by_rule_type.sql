-- Standardize icon_key so every BadgeRuleType maps 1-to-1 to a canonical icon_key
UPDATE badges
SET icon_key = CASE rule_type
    WHEN 'FIRST_LOG' THEN 'book-open'
    WHEN 'STREAK_DAYS' THEN 'flame'
    WHEN 'FRIENDS_COUNT' THEN 'users'
    WHEN 'MEALS_LOGGED' THEN 'utensils'
    WHEN 'WATER_GOAL_DAYS' THEN 'droplets'
    WHEN 'CALORIE_GOAL_DAYS' THEN 'target'
    WHEN 'WORKOUTS_LOGGED' THEN 'dumbbell'
    WHEN 'ACTIVE_MINUTES_TOTAL' THEN 'clock'
    WHEN 'WEIGHT_LOGS_COUNT' THEN 'scale'
    WHEN 'TOTAL_POINTS' THEN 'trophy'
    WHEN 'MEAL_PLANS_CREATED' THEN 'clipboard-list'
    ELSE icon_key
END;
