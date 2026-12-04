-- Remove challenge tables
DROP TABLE IF EXISTS user_challenges;
DROP TABLE IF EXISTS challenges;

-- Remove challenge-based badges and their user awards
DELETE FROM user_badges
WHERE badge_id IN (
    SELECT id FROM badges WHERE rule_type IN ('CHALLENGES_COMPLETED', 'CHALLENGE')
);

DELETE FROM badges
WHERE rule_type IN ('CHALLENGES_COMPLETED', 'CHALLENGE');

-- Tighten badge rule constraints to exclude removed challenge rule types
ALTER TABLE badges
    DROP CONSTRAINT IF EXISTS chk_badges_rule_type,
    DROP CONSTRAINT IF EXISTS chk_badges_threshold;

ALTER TABLE badges
    ADD CONSTRAINT chk_badges_rule_type
        CHECK (rule_type IN ('STREAK_DAYS', 'FIRST_LOG', 'FRIENDS_COUNT', 'WEIGHT_GOAL_REACHED')),
    ADD CONSTRAINT chk_badges_threshold
        CHECK (   (rule_type IN ('STREAK_DAYS', 'FRIENDS_COUNT')
                   AND threshold IS NOT NULL AND threshold > 0)
               OR (rule_type = 'FIRST_LOG' AND threshold = 1)
               OR (rule_type = 'WEIGHT_GOAL_REACHED' AND threshold IS NULL));

-- Remove historical challenge point transactions, notifications, and admin audit records
DELETE FROM point_transactions
WHERE source_type = 'CHALLENGE';

DELETE FROM notifications
WHERE type IN ('CHALLENGE_EXPIRING', 'CHALLENGE_COMPLETED');

DELETE FROM admin_audit_logs
WHERE action IN ('CHALLENGE_CREATED', 'CHALLENGE_UPDATED', 'CHALLENGE_STATUS_CHANGED');
