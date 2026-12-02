-- Allow VOICE as a valid log source on user_food_logs
DO $$
DECLARE
    constraint_name TEXT;
BEGIN
    SELECT con.conname
    INTO constraint_name
    FROM pg_constraint con
    JOIN pg_class rel ON rel.oid = con.conrelid
    JOIN pg_namespace nsp ON nsp.oid = rel.relnamespace
    WHERE rel.relname = 'user_food_logs'
      AND nsp.nspname = current_schema()
      AND con.contype = 'c'
      AND pg_get_constraintdef(con.oid) LIKE '%source%'
      AND pg_get_constraintdef(con.oid) LIKE '%AI_PHOTO%'
    LIMIT 1;

    IF constraint_name IS NOT NULL THEN
        EXECUTE format('ALTER TABLE user_food_logs DROP CONSTRAINT %I', constraint_name);
    END IF;
END $$;

ALTER TABLE user_food_logs
    ADD CONSTRAINT chk_user_food_logs_source
    CHECK (source IN ('AI_PHOTO', 'BARCODE', 'SEARCH', 'CUSTOM', 'MEAL_PLAN', 'COPY', 'VOICE'));
