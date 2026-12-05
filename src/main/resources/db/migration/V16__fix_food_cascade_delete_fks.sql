-- Allow deleting a user who owns custom foods referenced by their meal plans or food logs
ALTER TABLE meal_plan_foods
    DROP CONSTRAINT IF EXISTS meal_plan_foods_food_id_fkey,
    ADD CONSTRAINT meal_plan_foods_food_id_fkey
        FOREIGN KEY (food_id) REFERENCES foods (id) ON DELETE CASCADE;

ALTER TABLE user_food_logs
    DROP CONSTRAINT IF EXISTS user_food_logs_food_id_fkey,
    ADD CONSTRAINT user_food_logs_food_id_fkey
        FOREIGN KEY (food_id) REFERENCES foods (id) ON DELETE SET NULL;
