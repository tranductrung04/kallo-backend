-- ============================================================
-- V8: Standardize badge icon_key values to canonical semantic keys
-- shared across kallo-backend, kallo-frontend (mobile), and kallo-admin
-- ============================================================

UPDATE badges SET icon_key = 'book-open'   WHERE code = 'FIRST_LOG'           AND (icon_key IS NULL OR icon_key = 'first-log');
UPDATE badges SET icon_key = 'flame'       WHERE code = 'STREAK_7'            AND (icon_key IS NULL OR icon_key = 'streak-7');
UPDATE badges SET icon_key = 'calendar'    WHERE code = 'STREAK_30'           AND (icon_key IS NULL OR icon_key = 'streak-30');
UPDATE badges SET icon_key = 'crown'       WHERE code = 'STREAK_100'          AND (icon_key IS NULL OR icon_key = 'streak-100');
UPDATE badges SET icon_key = 'users'       WHERE code = 'FIRST_FRIEND'        AND (icon_key IS NULL OR icon_key = 'first-friend');
UPDATE badges SET icon_key = 'trophy'      WHERE code = 'CHALLENGER_1'        AND (icon_key IS NULL OR icon_key = 'challenger-1');
UPDATE badges SET icon_key = 'badge-check' WHERE code = 'CHALLENGER_5'        AND (icon_key IS NULL OR icon_key = 'challenger-5');
UPDATE badges SET icon_key = 'target'      WHERE code = 'WEIGHT_GOAL_REACHED' AND (icon_key IS NULL OR icon_key = 'weight-goal-reached');
