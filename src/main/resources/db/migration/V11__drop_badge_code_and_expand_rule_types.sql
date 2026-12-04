-- Remove unsupported WEIGHT_GOAL_REACHED badges and their user awards
DELETE FROM user_badges
WHERE badge_id IN (
    SELECT id FROM badges WHERE rule_type = 'WEIGHT_GOAL_REACHED'
);

DELETE FROM badges
WHERE rule_type = 'WEIGHT_GOAL_REACHED';

-- Drop code column and its constraints
ALTER TABLE badges
    DROP CONSTRAINT IF EXISTS chk_badges_code,
    DROP CONSTRAINT IF EXISTS badges_code_key,
    DROP COLUMN IF EXISTS code;

-- Update rule_type and threshold constraints to the expanded rule set
ALTER TABLE badges
    DROP CONSTRAINT IF EXISTS chk_badges_rule_type,
    DROP CONSTRAINT IF EXISTS chk_badges_threshold;

ALTER TABLE badges
    ADD CONSTRAINT chk_badges_rule_type
        CHECK (rule_type IN (
            'FIRST_LOG',
            'STREAK_DAYS',
            'FRIENDS_COUNT',
            'MEALS_LOGGED',
            'WATER_GOAL_DAYS',
            'CALORIE_GOAL_DAYS',
            'WORKOUTS_LOGGED',
            'ACTIVE_MINUTES_TOTAL',
            'WEIGHT_LOGS_COUNT',
            'TOTAL_POINTS',
            'MEAL_PLANS_CREATED'
        )),
    ADD CONSTRAINT chk_badges_threshold
        CHECK (
            (rule_type = 'FIRST_LOG' AND threshold = 1)
            OR (rule_type IN (
                'STREAK_DAYS',
                'FRIENDS_COUNT',
                'MEALS_LOGGED',
                'WATER_GOAL_DAYS',
                'CALORIE_GOAL_DAYS',
                'WORKOUTS_LOGGED',
                'ACTIVE_MINUTES_TOTAL',
                'WEIGHT_LOGS_COUNT',
                'TOTAL_POINTS',
                'MEAL_PLANS_CREATED'
            ) AND threshold IS NOT NULL AND threshold > 0)
        );
