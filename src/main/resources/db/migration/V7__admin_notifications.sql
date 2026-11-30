-- ========== NT-03: notification_templates ==========
CREATE TABLE notification_templates (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code          VARCHAR(50)   NOT NULL UNIQUE,
    name          VARCHAR(100)  NOT NULL,
    description   VARCHAR(500),
    title_vi      VARCHAR(200)  NOT NULL,
    body_vi       VARCHAR(1000) NOT NULL,
    title_en      VARCHAR(200),
    body_en       VARCHAR(1000),
    push_title_vi VARCHAR(200),
    push_body_vi  VARCHAR(1000),
    push_title_en VARCHAR(200),
    push_body_en  VARCHAR(1000),
    deep_link     VARCHAR(200),
    active        BOOLEAN       NOT NULL DEFAULT TRUE,
    version       INTEGER       NOT NULL DEFAULT 0,
    created_by    UUID          NOT NULL,
    updated_by    UUID          NOT NULL,
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT chk_notification_templates_code
        CHECK (code ~ '^[A-Z][A-Z0-9_]{1,49}$')
);

CREATE INDEX idx_notification_templates_active ON notification_templates (active, code);

-- ========== NT-01/02/04: notification_campaigns ==========
CREATE TABLE notification_campaigns (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    client_request_id UUID          NOT NULL,
    request_hash      VARCHAR(64)   NOT NULL,
    template_id       UUID REFERENCES notification_templates (id),
    name              VARCHAR(150)  NOT NULL,
    status            VARCHAR(20)   NOT NULL,
    audience_filter   JSONB         NOT NULL DEFAULT '{}'::jsonb,
    variables         JSONB         NOT NULL DEFAULT '{}'::jsonb,
    title_vi          VARCHAR(200)  NOT NULL,
    body_vi           VARCHAR(1000) NOT NULL,
    title_en          VARCHAR(200),
    body_en           VARCHAR(1000),
    push_title_vi     VARCHAR(200),
    push_body_vi      VARCHAR(1000),
    push_title_en     VARCHAR(200),
    push_body_en      VARCHAR(1000),
    deep_link         VARCHAR(200),
    scheduled_at      TIMESTAMPTZ,
    started_at        TIMESTAMPTZ,
    completed_at      TIMESTAMPTZ,
    cancelled_at      TIMESTAMPTZ,
    cancel_reason     VARCHAR(500),
    reason            VARCHAR(500),
    estimated_users   INTEGER       NOT NULL DEFAULT 0 CHECK (estimated_users >= 0),
    targeted_users    INTEGER       NOT NULL DEFAULT 0 CHECK (targeted_users >= 0),
    delivered_in_app  INTEGER       NOT NULL DEFAULT 0 CHECK (delivered_in_app >= 0),
    push_dispatched   INTEGER       NOT NULL DEFAULT 0 CHECK (push_dispatched >= 0),
    suppressed_count  INTEGER       NOT NULL DEFAULT 0 CHECK (suppressed_count >= 0),
    duplicate_count   INTEGER       NOT NULL DEFAULT 0 CHECK (duplicate_count >= 0),
    failed_count      INTEGER       NOT NULL DEFAULT 0 CHECK (failed_count >= 0),
    failure_summary   VARCHAR(500),
    version           INTEGER       NOT NULL DEFAULT 0,
    created_by        UUID          NOT NULL,
    updated_by        UUID          NOT NULL,
    cancelled_by      UUID,
    created_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT chk_notification_campaigns_status
        CHECK (status IN ('DRAFT', 'SCHEDULED', 'PROCESSING', 'COMPLETED', 'PARTIAL_FAILED', 'FAILED', 'CANCELLED')),
    CONSTRAINT uq_notification_campaigns_request
        UNIQUE (created_by, client_request_id)
);

CREATE INDEX idx_notification_campaigns_due
    ON notification_campaigns (scheduled_at ASC) WHERE status = 'SCHEDULED';
CREATE INDEX idx_notification_campaigns_created
    ON notification_campaigns (created_at DESC, id DESC);
CREATE INDEX idx_notification_campaigns_status
    ON notification_campaigns (status, created_at DESC);

-- ========== Indexes ho tro audience targeting & thong ke live ==========
CREATE INDEX idx_device_tokens_platform_version
    ON device_tokens (platform, app_version, user_id);
CREATE INDEX idx_notifications_campaign_dedupe
    ON notifications (dedupe_key) WHERE dedupe_key LIKE 'campaign:%';
