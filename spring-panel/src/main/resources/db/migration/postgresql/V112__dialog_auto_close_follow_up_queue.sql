-- New closes only. No historical task inference or backfill.
CREATE TABLE dialog_auto_close_follow_up_queue (
 id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 ticket_user_id BIGINT NOT NULL,
 ticket_id TEXT NOT NULL,
 ticket_public_id VARCHAR(32) NOT NULL CHECK(ticket_public_id ~ '^[0-9a-f]{32}$'),
 ticket_scope_kind VARCHAR(16) NOT NULL,
 ticket_business_id BIGINT,
 channel_id BIGINT NOT NULL,
 closure_number INTEGER NOT NULL CHECK(closure_number > 0),
 closed_at TIMESTAMPTZ NOT NULL,
 feedback_context_epoch UUID NOT NULL,
 owner_user_id BIGINT NOT NULL,
 owner_username TEXT NOT NULL,
 payload JSONB NOT NULL CHECK(jsonb_typeof(payload)='object'),
 state VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK(state IN ('PENDING','DONE')),
 task_id BIGINT,
 attempt_count INTEGER NOT NULL DEFAULT 0 CHECK(attempt_count >= 0),
 available_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 completed_at TIMESTAMPTZ,
 last_error TEXT,
 UNIQUE(ticket_public_id,closure_number),
 CHECK((ticket_scope_kind='BUSINESS' AND ticket_business_id IS NOT NULL AND ticket_business_id>0) OR (ticket_scope_kind='UNRESOLVED' AND ticket_business_id IS NULL)),
 CHECK((state='PENDING' AND task_id IS NULL AND completed_at IS NULL) OR (state='DONE' AND task_id IS NOT NULL AND completed_at IS NOT NULL))
);
CREATE INDEX idx_auto_close_follow_up_pending ON dialog_auto_close_follow_up_queue(available_at,id) WHERE state='PENDING';
CREATE FUNCTION protect_auto_close_follow_up_intent() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF ROW(NEW.ticket_user_id,NEW.ticket_id,NEW.ticket_public_id,NEW.ticket_scope_kind,NEW.ticket_business_id,
        NEW.channel_id,NEW.closure_number,NEW.closed_at,NEW.feedback_context_epoch,NEW.owner_user_id,NEW.owner_username,NEW.payload,NEW.created_at)
    IS DISTINCT FROM
    ROW(OLD.ticket_user_id,OLD.ticket_id,OLD.ticket_public_id,OLD.ticket_scope_kind,OLD.ticket_business_id,
        OLD.channel_id,OLD.closure_number,OLD.closed_at,OLD.feedback_context_epoch,OLD.owner_user_id,OLD.owner_username,OLD.payload,OLD.created_at)
    OR OLD.state='DONE' THEN
  RAISE EXCEPTION 'Auto-close intent identity and completed result are immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END; $$;
CREATE TRIGGER trg_auto_close_follow_up_intent BEFORE UPDATE ON dialog_auto_close_follow_up_queue
 FOR EACH ROW EXECUTE FUNCTION protect_auto_close_follow_up_intent();
