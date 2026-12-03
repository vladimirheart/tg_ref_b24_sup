-- New registrations only. Historical receipts are not guessed or replayed.
CREATE TABLE client_ticket_receipt_delivery (
 ticket_public_id VARCHAR(32) PRIMARY KEY CHECK(ticket_public_id ~ '^[0-9a-f]{32}$'),
 ticket_user_id BIGINT NOT NULL CHECK(ticket_user_id > 0),
 ticket_id TEXT NOT NULL,
 channel_id BIGINT NOT NULL CHECK(channel_id > 0),
 platform VARCHAR(16) NOT NULL CHECK(platform IN ('telegram','vk','max')),
 request_number TEXT,
 state VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK(state IN ('PENDING','SENDING','RETRY','SENT')),
 claim_key VARCHAR(36),
 attempt_count INTEGER NOT NULL DEFAULT 0 CHECK(attempt_count >= 0),
 available_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 claimed_at TIMESTAMPTZ,
 sent_at TIMESTAMPTZ,
 provider_message_id BIGINT,
 last_error TEXT,
 created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
 updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_client_ticket_receipt_pending ON client_ticket_receipt_delivery(available_at,created_at)
 WHERE state <> 'SENT';
CREATE FUNCTION protect_client_ticket_receipt_owner() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
 IF ROW(NEW.ticket_public_id,NEW.ticket_user_id,NEW.ticket_id,NEW.channel_id,NEW.platform,NEW.created_at)
  IS DISTINCT FROM ROW(OLD.ticket_public_id,OLD.ticket_user_id,OLD.ticket_id,OLD.channel_id,OLD.platform,OLD.created_at)
  OR OLD.state='SENT'
  OR (OLD.request_number IS NOT NULL AND NEW.request_number IS DISTINCT FROM OLD.request_number) THEN
  RAISE EXCEPTION 'Receipt owner, number and successful delivery are immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END; $$;
CREATE TRIGGER trg_client_ticket_receipt_owner BEFORE UPDATE ON client_ticket_receipt_delivery
 FOR EACH ROW EXECUTE FUNCTION protect_client_ticket_receipt_owner();
