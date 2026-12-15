-- New V2 registrations only. No backfill and no change to receipt/operator retry policies.
CREATE TABLE registration_notice_delivery (
 ticket_public_id VARCHAR(32) NOT NULL CHECK(ticket_public_id ~ '^[0-9a-f]{32}$'),
 kind VARCHAR(24) NOT NULL CHECK(kind IN ('SUPPORT_CHAT','LEGACY_VK_RATING')),
 ticket_user_id BIGINT NOT NULL CHECK(ticket_user_id>0), ticket_id TEXT NOT NULL,
 channel_id BIGINT NOT NULL CHECK(channel_id>0), platform VARCHAR(16) NOT NULL CHECK(platform IN ('telegram','vk','max')),
 business_id BIGINT, is_general BOOLEAN NOT NULL, business_work_revision BIGINT NOT NULL,
 recipient TEXT NOT NULL, token_sha256 VARCHAR(64) NOT NULL CHECK(token_sha256 ~ '^[0-9a-f]{64}$'),
 network_sha256 VARCHAR(64) NOT NULL, credential_id BIGINT, payload TEXT NOT NULL,
 request_number TEXT, state VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK(state IN ('PENDING','SENDING','RETRY','SENT','UNKNOWN','CANCELLED','FAILED')),
 claim_key UUID, attempt_count INTEGER NOT NULL DEFAULT 0 CHECK(attempt_count>=0),
 available_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP, claimed_at TIMESTAMPTZ,
 created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP, updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 last_error TEXT, provider_message_id BIGINT,
 PRIMARY KEY(ticket_public_id,kind), CHECK(NOT is_general OR business_id IS NULL)
);
CREATE INDEX registration_notice_pending ON registration_notice_delivery(available_at,created_at) WHERE state IN ('PENDING','RETRY','SENDING');
CREATE FUNCTION protect_registration_notice_intent() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF ROW(NEW.ticket_public_id,NEW.kind,NEW.ticket_user_id,NEW.ticket_id,NEW.channel_id,NEW.platform,NEW.business_id,NEW.is_general,
        NEW.business_work_revision,NEW.recipient,NEW.token_sha256,NEW.network_sha256,NEW.credential_id,NEW.payload,NEW.created_at)
 IS DISTINCT FROM ROW(OLD.ticket_public_id,OLD.kind,OLD.ticket_user_id,OLD.ticket_id,OLD.channel_id,OLD.platform,OLD.business_id,OLD.is_general,
        OLD.business_work_revision,OLD.recipient,OLD.token_sha256,OLD.network_sha256,OLD.credential_id,OLD.payload,OLD.created_at)
 OR OLD.state IN ('SENT','UNKNOWN','CANCELLED','FAILED')
 OR OLD.request_number IS NOT NULL AND NEW.request_number IS DISTINCT FROM OLD.request_number THEN
  RAISE EXCEPTION 'Registration notice identity and terminal outcome are immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END; $$;
CREATE TRIGGER registration_notice_identity BEFORE UPDATE ON registration_notice_delivery FOR EACH ROW EXECUTE FUNCTION protect_registration_notice_intent();

-- Keep source-event time separate from actual transport admission; never rewrite history.
ALTER TABLE integration_inbound_event_inbox ADD COLUMN transport_received_at TIMESTAMPTZ;
ALTER TABLE integration_inbound_event_inbox ALTER COLUMN transport_received_at SET DEFAULT clock_timestamp();
