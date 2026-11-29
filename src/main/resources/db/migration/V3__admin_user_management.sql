CREATE TABLE admin_audit_logs (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_id    UUID        NOT NULL,
    action      VARCHAR(50) NOT NULL,
    target_type VARCHAR(30) NOT NULL,
    target_id   UUID        NOT NULL,
    reason      VARCHAR(500),
    metadata    JSONB       NOT NULL DEFAULT '{}'::jsonb,
    ip_address  VARCHAR(45),
    request_id  VARCHAR(100),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_admin_audit_target ON admin_audit_logs (target_type, target_id, created_at DESC);
CREATE INDEX idx_admin_audit_actor  ON admin_audit_logs (actor_id, created_at DESC);
CREATE INDEX idx_admin_audit_time   ON admin_audit_logs (created_at DESC);

CREATE INDEX idx_users_created_at        ON users (created_at DESC, id);
CREATE INDEX idx_users_email_trgm        ON users USING gin (lower(email) gin_trgm_ops);
CREATE INDEX idx_users_display_name_trgm ON users USING gin (lower(display_name) gin_trgm_ops);
