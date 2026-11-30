-- ========== Dọn dữ liệu trước khi thêm ràng buộc ==========
UPDATE activity_types SET name_vi = 'Bóng vợt Lacrosse'    WHERE code = 'LACROSSE';
UPDATE activity_types SET name_vi = 'Bóng vợt Racquetball' WHERE code = 'RACQUETBALL';

-- ========== CT-01: activity_types ==========
ALTER TABLE activity_types
    ADD COLUMN version    INTEGER     NOT NULL DEFAULT 0,
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD CONSTRAINT chk_activity_types_code
        CHECK (code ~ '^[A-Z][A-Z0-9_]{1,39}$'),
    ADD CONSTRAINT chk_activity_types_category
        CHECK (category IN ('WALKING', 'RUNNING', 'CYCLING', 'SWIMMING',
                            'MIND_BODY', 'SPORT', 'GYM', 'CARDIO', 'OTHER')),
    ADD CONSTRAINT chk_activity_types_met_range
        CHECK ((met_light    IS NULL OR (met_light    > 0 AND met_light    <= 25))
           AND (met_vigorous IS NULL OR (met_vigorous > 0 AND met_vigorous <= 25))),
    ADD CONSTRAINT chk_activity_types_met_order
        CHECK ((met_light    IS NULL OR met_light    <= met_moderate)
           AND (met_vigorous IS NULL OR met_vigorous >= met_moderate));

CREATE UNIQUE INDEX uq_activity_types_name_vi ON activity_types (lower(name_vi));

-- ========== CT-02: chronic_conditions ==========
ALTER TABLE chronic_conditions
    ADD COLUMN version    INTEGER     NOT NULL DEFAULT 0,
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD CONSTRAINT chk_chronic_conditions_code
        CHECK (code ~ '^[A-Z][A-Z0-9_]{1,49}$');

CREATE UNIQUE INDEX uq_chronic_conditions_name ON chronic_conditions (lower(name));

-- ========== Audit: đích có khóa chuỗi ==========
ALTER TABLE admin_audit_logs ADD COLUMN target_key VARCHAR(100);

CREATE INDEX idx_admin_audit_target_key
    ON admin_audit_logs (target_type, target_key, created_at DESC)
    WHERE target_key IS NOT NULL;

CREATE INDEX idx_admin_audit_target_id ON admin_audit_logs (target_id, created_at DESC);

-- ========== Index đếm lượt dùng loại vận động ==========
CREATE INDEX idx_activity_logs_type ON activity_logs (activity_type) WHERE deleted_at IS NULL;
