-- New report configurations only. Existing enabled drafts do not opt into delivery.
CREATE TABLE scheduled_dialog_register_delivery (
 id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 revision UUID NOT NULL,
 scheduled_for TIMESTAMPTZ NOT NULL,
 config_json JSONB NOT NULL,
 status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','preparing','sending','sent','failed','unknown','cancelled')),
 attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
 next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 claimed_at TIMESTAMPTZ,
 finished_at TIMESTAMPTZ,
 provider_message_id BIGINT,
 error TEXT,
 created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 UNIQUE (revision,scheduled_for)
);
CREATE INDEX scheduled_dialog_register_pending ON scheduled_dialog_register_delivery(next_attempt_at,id) WHERE status='pending';
