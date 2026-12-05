ALTER TABLE user_game_settings
    ALTER COLUMN share_steps SET DEFAULT TRUE;

UPDATE user_game_settings
SET share_steps = TRUE
WHERE share_steps = FALSE;
