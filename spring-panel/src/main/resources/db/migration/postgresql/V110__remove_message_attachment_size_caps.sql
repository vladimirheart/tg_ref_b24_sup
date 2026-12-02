-- Remove product byte caps without changing existing records or weakening identity/hash checks.
ALTER TABLE dialog_internal_attachments
    DROP CONSTRAINT dialog_internal_attachments_file_size_check;
ALTER TABLE dialog_internal_attachments
    ADD CONSTRAINT dialog_internal_attachments_file_size_check CHECK (file_size > 0);

ALTER TABLE general_ticket_document_replies
    DROP CONSTRAINT general_ticket_document_replies_payload_check;
ALTER TABLE general_ticket_document_replies
    ADD CONSTRAINT general_ticket_document_replies_payload_check CHECK (octet_length(payload) > 0);

-- Keep the actual sanitized API/proxy rejection visible after navigation/reload.
ALTER TABLE general_ticket_document_replies ADD COLUMN delivery_error TEXT;
