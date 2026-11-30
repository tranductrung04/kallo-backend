-- ========== GM-01: badges ==========
ALTER TABLE badges
    ADD COLUMN version INTEGER NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_badges_code
        CHECK (code ~ '^[A-Z][A-Z0-9_]{1,49}$'),
    ADD CONSTRAINT chk_badges_rule_type
        CHECK (rule_type IN ('STREAK_DAYS', 'FIRST_LOG', 'FRIENDS_COUNT',
                             'CHALLENGES_COMPLETED', 'WEIGHT_GOAL_REACHED', 'CHALLENGE')),
    ADD CONSTRAINT chk_badges_threshold
        CHECK (   (rule_type IN ('STREAK_DAYS', 'FRIENDS_COUNT', 'CHALLENGES_COMPLETED')
                   AND threshold IS NOT NULL AND threshold > 0)
               OR (rule_type = 'FIRST_LOG' AND threshold = 1)
               OR (rule_type IN ('WEIGHT_GOAL_REACHED', 'CHALLENGE') AND threshold IS NULL));

-- ========== GM-01: challenges ==========
ALTER TABLE challenges
    ADD COLUMN version INTEGER NOT NULL DEFAULT 0;

-- ========== GM-02: index cho thong ke ==========
CREATE INDEX idx_user_badges_badge
    ON user_badges (badge_id, earned_at DESC);
CREATE INDEX idx_user_challenges_challenge_status
    ON user_challenges (challenge_id, status);
CREATE INDEX idx_point_transactions_source
    ON point_transactions (source_type, source_id);

-- ========== GM-03: cho phep diem am, chi voi ADMIN_ADJUSTMENT ==========
DO $$
DECLARE c TEXT;
BEGIN
    FOR c IN
        SELECT conname FROM pg_constraint
        WHERE conrelid = 'point_transactions'::regclass
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%points > 0%'
    LOOP
        EXECUTE format('ALTER TABLE point_transactions DROP CONSTRAINT %I', c);
    END LOOP;
END $$;

ALTER TABLE point_transactions
    ADD CONSTRAINT chk_point_transactions_points
        CHECK (points <> 0 AND (points > 0 OR source_type = 'ADMIN_ADJUSTMENT'));

-- ========== GM-03: lich su dieu chinh ==========
CREATE TABLE game_adjustments (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id           UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    actor_id          UUID         NOT NULL,
    kind              VARCHAR(20)  NOT NULL,
    points_delta      INTEGER,
    date_from         DATE,
    date_to           DATE,
    reset_longest     BOOLEAN      NOT NULL DEFAULT FALSE,
    reason            VARCHAR(500) NOT NULL,
    client_request_id UUID         NOT NULL,
    request_hash      VARCHAR(64)  NOT NULL,
    before_state      JSONB        NOT NULL,
    after_state       JSONB        NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT chk_game_adjustments_kind
        CHECK (kind IN ('POINTS', 'STREAK_GRANT', 'STREAK_REVOKE', 'STREAK_CLEAR')),
    CONSTRAINT chk_game_adjustments_shape
        CHECK (   (kind = 'POINTS' AND points_delta IS NOT NULL AND points_delta <> 0
                   AND date_from IS NULL AND date_to IS NULL)
               OR (kind <> 'POINTS' AND points_delta IS NULL
                   AND date_from IS NOT NULL AND date_to IS NOT NULL AND date_to >= date_from)),
    CONSTRAINT chk_game_adjustments_reason
        CHECK (char_length(btrim(reason)) >= 5),
    CONSTRAINT uq_game_adjustments_request UNIQUE (actor_id, client_request_id)
);
CREATE INDEX idx_game_adjustments_user ON game_adjustments (user_id, created_at DESC);

-- ========== GM-03: ghi de streak theo ngay ==========
CREATE TABLE streak_day_overrides (
    user_id       UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    local_date    DATE        NOT NULL,
    kind          VARCHAR(10) NOT NULL CHECK (kind IN ('GRANT', 'REVOKE')),
    adjustment_id UUID        NOT NULL REFERENCES game_adjustments (id),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, local_date)
);
