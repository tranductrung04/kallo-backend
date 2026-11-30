ALTER TABLE foods
    ADD COLUMN version              INTEGER     NOT NULL DEFAULT 0,
    ADD COLUMN nutrition_mode       VARCHAR(10) NOT NULL DEFAULT 'MANUAL',
    ADD COLUMN allergen_reviewed_at TIMESTAMPTZ,
    ADD CONSTRAINT chk_foods_nutrition_mode CHECK (nutrition_mode IN ('MANUAL', 'RECIPE'));

ALTER TABLE ingredients
    ADD COLUMN version INTEGER NOT NULL DEFAULT 0;

-- D2: user custom foods and OFF foods start unverified
UPDATE foods SET is_verified = FALSE
WHERE owner_user_id IS NOT NULL OR source = 'OFF';

-- D6: AI model label -> class id
CREATE TABLE ai_food_classes (
    class_id   INTEGER PRIMARY KEY CHECK (class_id BETWEEN 0 AND 67 AND class_id <> 27),
    label      VARCHAR(255) NOT NULL UNIQUE,
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

INSERT INTO ai_food_classes (class_id, label)
SELECT vietfood_class_id, name_unaccented
FROM foods
WHERE vietfood_class_id IS NOT NULL;

-- D7: persistent barcode lookup failure queue
CREATE TABLE barcode_lookup_failures (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    barcode       VARCHAR(64) NOT NULL UNIQUE,
    miss_count    INTEGER     NOT NULL DEFAULT 1,
    first_seen_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    status        VARCHAR(10) NOT NULL DEFAULT 'OPEN'
                  CHECK (status IN ('OPEN', 'RESOLVED', 'IGNORED')),
    food_id       UUID REFERENCES foods (id) ON DELETE SET NULL
);
CREATE INDEX idx_barcode_failures_queue
    ON barcode_lookup_failures (status, miss_count DESC, last_seen_at DESC);

-- FM-06: user food submissions
CREATE TABLE food_submissions (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    food_id           UUID        NOT NULL REFERENCES foods (id) ON DELETE CASCADE,
    user_id           UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    status            VARCHAR(10) NOT NULL DEFAULT 'PENDING'
                      CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')),
    snapshot          JSONB       NOT NULL,
    published_food_id UUID REFERENCES foods (id),
    reviewed_by       UUID,
    reviewed_at       TIMESTAMPTZ,
    reject_reason     VARCHAR(500),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_food_submissions_pending ON food_submissions (food_id) WHERE status = 'PENDING';
CREATE INDEX idx_food_submissions_queue ON food_submissions (status, created_at);
CREATE INDEX idx_food_submissions_user  ON food_submissions (user_id, created_at DESC);
