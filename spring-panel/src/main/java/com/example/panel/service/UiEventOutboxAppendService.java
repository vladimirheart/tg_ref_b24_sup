package com.example.panel.service;

import java.lang.management.ManagementFactory;
import java.time.OffsetDateTime;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class UiEventOutboxAppendService {

    private static final int MAX_COUNTER_VALUE = 999;

    private final JdbcTemplate jdbcTemplate;
    private final LegacyTicketIdJdbcGuard legacyTicketIdJdbcGuard;
    private final long nodeId;
    private final AtomicInteger counter = new AtomicInteger(0);

    public UiEventOutboxAppendService(JdbcTemplate jdbcTemplate,
                                      LegacyTicketIdJdbcGuard legacyTicketIdJdbcGuard) {
        this.jdbcTemplate = jdbcTemplate;
        this.legacyTicketIdJdbcGuard = legacyTicketIdJdbcGuard;
        this.nodeId = resolveNodeId();
    }

    /** Body-free durable invalidation, written in the same transaction as the internal message/read marker. */
    public void publishInternalMessagesChanged(UiEventTicketScope scope) {
        if (scope == null || !scope.isValid()) return; // GENERAL keeps its existing dedicated path/polling.
        int inserted = jdbcTemplate.update("""
            INSERT INTO ui_event_outbox(id,event_type,ticket_id,channel_id,created_at,
                ticket_user_id,ticket_public_id,ticket_scope_kind,ticket_business_id)
            SELECT ?,'dialog_internal_changed',owner.ticket_id,owner.channel_id,CURRENT_TIMESTAMP,
                owner.user_id,owner.ticket_public_id,?,owner.business_id
            FROM tickets owner WHERE owner.user_id=? AND owner.ticket_id=? AND owner.ticket_public_id=?
                AND owner.business_id IS NOT DISTINCT FROM CAST(? AS BIGINT) AND owner.is_general=FALSE
                AND (CASE WHEN owner.business_id IS NULL THEN 'UNRESOLVED' ELSE 'BUSINESS' END)=?
                AND 1=(SELECT count(*) FROM tickets collision WHERE collision.ticket_id=owner.ticket_id)
            """, nextEventId(),scope.scopeKind(),scope.ticketUserId(),scope.ticketId(),scope.ticketPublicId(),scope.businessId(),scope.scopeKind());
        if (inserted != 1) throw new IllegalStateException("Internal message event owner changed");
    }

    public void publishTicketReopened(String ticketId, Long channelId, String text) {
        append("ticket_reopened", ticketId, channelId, text, null, null, null);
    }

    /** New BUSINESS text only, bound to the exact history child in the ingestion transaction. No backfill. */
    public boolean publishClientMessage(TicketContext context,long historyId) {
        if(context==null || !Boolean.FALSE.equals(context.general()) || context.businessId()==null
            || context.publicId()==null || !context.publicId().matches("[a-f0-9]{32}") || historyId<1) return false;
        return jdbcTemplate.update("""
            INSERT INTO ui_event_outbox(id,event_type,ticket_id,channel_id,message_text,message_type,created_at,
                ticket_user_id,ticket_public_id,ticket_scope_kind,ticket_business_id,incoming_history_id)
            SELECT ?,'client_message_created',owner.ticket_id,owner.channel_id,history.message,'text',history.timestamp,
                owner.user_id,owner.ticket_public_id,'BUSINESS',owner.business_id,history.id
            FROM tickets owner JOIN chat_history history ON history.id=? AND history.ticket_owner_user_id=owner.user_id
                AND history.user_id=owner.user_id AND history.ticket_id=owner.ticket_id
                AND history.ticket_public_id=owner.ticket_public_id AND history.channel_id=owner.channel_id
            WHERE owner.user_id=? AND owner.ticket_id=? AND owner.ticket_public_id=? AND owner.business_id=?
                AND owner.channel_id=? AND owner.is_general=FALSE
                AND 1=(SELECT COUNT(*) FROM tickets collision WHERE collision.ticket_id=owner.ticket_id)
                AND history.sender='client' AND history.message_type='text' AND history.deleted_at IS NULL
                AND NULLIF(btrim(history.attachment),'') IS NULL AND history.timestamp IS NOT NULL
            """,nextEventId(),historyId,context.userId(),context.ticketId(),context.publicId(),context.businessId(),context.channelId())==1;
    }

    public void publishClientMessageEdited(String ticketId, Long channelId, String text) {
        append("client_message_edited", ticketId, channelId, text, null, null, null);
    }

    public void publishOperatorMessageEdited(String ticketId, Long channelId, String text) {
        append("operator_message_edited", ticketId, channelId, text, null, null, null);
    }

    public void publishFeedbackCreated(String ticketId, Long channelId, Integer rating) {
        append("feedback_created", ticketId, channelId, null, null, null, rating);
    }

    public void publishTicketReopened(TicketContext context, String text) {
        appendExpected("ticket_reopened", context, text, null);
    }

    public void publishClientMessageEdited(TicketContext context, String text) {
        appendExpected("client_message_edited", context, text, null);
    }

    public void publishOperatorMessageEdited(TicketContext context, String text) {
        appendExpected("operator_message_edited", context, text, null);
    }

    public void publishFeedbackCreated(TicketContext context, Integer rating) {
        appendExpected("feedback_created", context, null, rating);
    }

    /** Raw transport snapshot, including GENERAL/legacy nulls; not a recipient authorization. */
    public record TicketContext(String ticketId, Long userId, Long channelId, String publicId,
                                Long businessId, Boolean general) {
    }

    private void appendExpected(String eventType, TicketContext context, String messageText, Integer rating) {
        if (context == null || !StringUtils.hasText(context.ticketId()) || context.general() == null
                || !legacyTicketIdJdbcGuard.hasUniqueTicket(context.ticketId())) {
            return;
        }
        String kind = Boolean.TRUE.equals(context.general()) ? "GENERAL"
                : context.businessId() == null ? "UNRESOLVED" : "BUSINESS";
        jdbcTemplate.update("""
                INSERT INTO ui_event_outbox(
                    id, event_type, ticket_id, channel_id, message_text, message_type, attachment, rating, created_at,
                    ticket_user_id, ticket_public_id, ticket_scope_kind, ticket_business_id
                ) SELECT CAST(? AS BIGINT), CAST(? AS TEXT), CAST(? AS TEXT), CAST(? AS BIGINT),
                         CAST(? AS TEXT), NULL, NULL, CAST(? AS INTEGER), CAST(? AS TIMESTAMP WITH TIME ZONE),
                         CAST(? AS BIGINT), CAST(? AS TEXT), CAST(? AS TEXT), CAST(? AS BIGINT)
                    FROM tickets owner
                   WHERE owner.ticket_id = ?
                     AND owner.user_id IS NOT DISTINCT FROM CAST(? AS BIGINT)
                     AND owner.channel_id IS NOT DISTINCT FROM CAST(? AS BIGINT)
                     AND owner.ticket_public_id IS NOT DISTINCT FROM CAST(? AS TEXT)
                     AND owner.business_id IS NOT DISTINCT FROM CAST(? AS BIGINT)
                     AND owner.is_general IS NOT DISTINCT FROM CAST(? AS BOOLEAN)
                     AND 1 = (SELECT COUNT(*) FROM tickets candidate WHERE candidate.ticket_id = owner.ticket_id)
                """,
                nextEventId(), eventType, context.ticketId(), context.channelId(), trimToNull(messageText),
                rating, OffsetDateTime.now(), context.userId(), context.publicId(), kind, context.businessId(),
                context.ticketId(), context.userId(), context.channelId(), context.publicId(), context.businessId(), context.general()
        );
    }

    public void publishTicketClosed(String ticketId, Long channelId, String text, boolean automatic) {
        append(automatic ? "ticket_closed_auto" : "ticket_closed", ticketId, channelId, text, null, null, null);
    }

    public void append(String eventType,
                       String ticketId,
                       Long channelId,
                       String messageText,
                       String messageType,
                       String attachment,
                       Integer rating) {
        if (!StringUtils.hasText(eventType)
                || !StringUtils.hasText(ticketId)
                || !legacyTicketIdJdbcGuard.hasUniqueTicket(ticketId)) {
            return;
        }
        jdbcTemplate.update("""
                INSERT INTO ui_event_outbox(
                    id, event_type, ticket_id, channel_id, message_text, message_type, attachment, rating, created_at,
                    ticket_user_id, ticket_public_id, ticket_scope_kind, ticket_business_id
                ) SELECT CAST(? AS BIGINT), CAST(? AS TEXT), CAST(? AS TEXT), CAST(? AS BIGINT),
                         CAST(? AS TEXT), CAST(? AS TEXT), CAST(? AS TEXT), CAST(? AS INTEGER),
                         CAST(? AS TIMESTAMP WITH TIME ZONE),
                         owner.user_id, owner.ticket_public_id,
                         CASE WHEN owner.is_general = TRUE THEN 'GENERAL'
                              WHEN owner.business_id IS NULL THEN 'UNRESOLVED' ELSE 'BUSINESS' END,
                         owner.business_id
                    FROM tickets owner
                   WHERE owner.ticket_id = ? AND owner.is_general IS NOT NULL
                     AND (SELECT COUNT(*) FROM tickets candidate WHERE candidate.ticket_id = owner.ticket_id) = 1
                """,
                nextEventId(),
                eventType.trim(),
                ticketId,
                channelId,
                trimToNull(messageText),
                trimToNull(messageType),
                trimToNull(attachment),
                rating,
                OffsetDateTime.now(),
                ticketId
        );
    }

    synchronized long nextEventId() {
        long nowMillis = System.currentTimeMillis();
        int nextCounter = counter.updateAndGet(current -> current >= MAX_COUNTER_VALUE ? 0 : current + 1);
        return (nowMillis * 1_000_000L) + (nodeId * 1_000L) + nextCounter;
    }

    private long resolveNodeId() {
        String runtimeName = ManagementFactory.getRuntimeMXBean().getName();
        return Math.floorMod(runtimeName == null ? 0 : runtimeName.hashCode(), 1_000);
    }

    private String trimToNull(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String normalized = value.trim();
        return normalized.isEmpty() ? null : normalized;
    }
}
