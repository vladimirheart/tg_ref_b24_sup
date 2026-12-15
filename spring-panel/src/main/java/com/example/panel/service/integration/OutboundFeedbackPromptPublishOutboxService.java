package com.example.panel.service.integration;

import com.example.panel.runtime.RuntimeWorkload;
import com.example.panel.runtime.RuntimeRole;
import com.example.panel.runtime.RuntimeReplicaPolicy;
import com.example.panel.config.IntegrationRabbitProperties;
import com.example.panel.service.RuntimeCoordinationService;
import com.example.panel.service.LegacyTicketIdJdbcGuard;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

@Service
public class OutboundFeedbackPromptPublishOutboxService {

    private static final Logger log = LoggerFactory.getLogger(OutboundFeedbackPromptPublishOutboxService.class);
    private static final Duration DISPATCH_LEASE_TTL = Duration.ofSeconds(45);
    private static final Duration STALE_PROCESSING_TIMEOUT = Duration.ofMinutes(5);
    private static final int BATCH_SIZE = 50;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final RabbitTemplate rabbitTemplate;
    private final IntegrationRabbitProperties rabbitProperties;
    private final RuntimeCoordinationService runtimeCoordinationService;
    private final LegacyTicketIdJdbcGuard legacyTicketIdJdbcGuard;
    private final TransactionTemplate publicationTransaction;

    public OutboundFeedbackPromptPublishOutboxService(JdbcTemplate jdbcTemplate,
                                                      ObjectMapper objectMapper,
                                                      RabbitTemplate rabbitTemplate,
                                                      IntegrationRabbitProperties rabbitProperties,
                                                      RuntimeCoordinationService runtimeCoordinationService,
                                                      LegacyTicketIdJdbcGuard legacyTicketIdJdbcGuard) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.rabbitTemplate = rabbitTemplate;
        this.rabbitProperties = rabbitProperties;
        this.runtimeCoordinationService = runtimeCoordinationService;
        this.legacyTicketIdJdbcGuard = legacyTicketIdJdbcGuard;
        // The relay is JDBC-only. Give each delivery its own bounded transaction,
        // independent of any enqueue/JPA caller; claims and retries remain outside it.
        this.publicationTransaction = new TransactionTemplate(new JdbcTransactionManager(
            Objects.requireNonNull(jdbcTemplate.getDataSource(), "Feedback relay requires a datasource.")));
        this.publicationTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.publicationTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.publicationTransaction.setTimeout(30);
    }

    public void enqueue(OutboundFeedbackPromptEvent event,
                        String routingKey) {
        if (event == null || !StringUtils.hasText(event.eventId()) || !StringUtils.hasText(routingKey)) {
            throw new IllegalArgumentException("Outbound feedback prompt outbox requires event id and routing key.");
        }
        if (!legacyTicketIdJdbcGuard.hasUniqueTicket(event.ticketId())) {
            throw new IllegalArgumentException("Outbound feedback prompt requires a unique legacy ticket id.");
        }
        FeedbackTicketContext context = currentContext(event);
        if (context == null) {
            throw new IllegalArgumentException("Outbound feedback prompt requires a current captured pending context.");
        }
        String payload = toJson(event, context);
        // Serialization may invoke application code; never replace the captured generation afterward.
        if (!context.equals(currentContext(event))) {
            throw new IllegalArgumentException("Outbound feedback prompt pending context changed before enqueue.");
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbcTemplate.update("""
                INSERT INTO integration_transport_outbox (
                    event_id,
                    transport_source,
                    event_kind,
                    exchange_name,
                    routing_key,
                    payload_json,
                    channel_id,
                    user_id,
                    ticket_id,
                    request_id,
                    status,
                    attempt_count,
                    available_at,
                    created_at,
                    updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
            event.eventId(),
            "panel.outbound.feedback",
            normalize(event.eventType()),
            rabbitProperties.getOutboundExchange(),
            routingKey.trim(),
            payload,
            event.channelId(),
            event.userId(),
            event.ticketId(),
            event.requestId(),
            "queued",
            0,
            timestamp(now),
            timestamp(now),
            timestamp(now)
        );
    }

    public void dispatchScheduled() {
        runtimeCoordinationService.runWithLease(
            "integration-transport-outbox-dispatch",
            DISPATCH_LEASE_TTL,
            this::dispatchBatch
        );
    }

    void dispatchBatch() {
        recoverStaleProcessing();
        List<String> eventIds = jdbcTemplate.query("""
                SELECT event_id
                  FROM integration_transport_outbox
                 WHERE transport_source = 'panel.outbound.feedback'
                   AND status IN ('queued', 'failed')
                   AND (available_at IS NULL OR available_at <= CURRENT_TIMESTAMP)
                 ORDER BY created_at ASC, event_id ASC
                 LIMIT ?
                """,
            (rs, rowNum) -> rs.getString("event_id"),
            BATCH_SIZE
        );
        for (String eventId : eventIds) {
            com.example.panel.service.RuntimeLeaseGuard.check();
            if (!claim(eventId)) {
                continue;
            }
            OutboxEntry entry = load(eventId);
            if (entry == null) {
                continue;
            }
            try {
                publicationTransaction.executeWithoutResult(status -> {
                    try {
                        publish(entry);
                        markPublished(eventId);
                    } catch (Exception ex) {
                        throw new IllegalStateException(ex.getMessage(), ex);
                    }
                });
            } catch (Exception ex) {
                markFailed(entry, ex);
            }
        }
    }

    private void recoverStaleProcessing() {
        jdbcTemplate.update("""
                UPDATE integration_transport_outbox
                   SET status = 'queued',
                       processing_started_at = NULL,
                       available_at = CURRENT_TIMESTAMP,
                       updated_at = CURRENT_TIMESTAMP
                 WHERE status = 'processing'
                   AND transport_source = 'panel.outbound.feedback'
                   AND processing_started_at IS NOT NULL
                   AND processing_started_at < ?
                """,
            timestamp(OffsetDateTime.now(ZoneOffset.UTC).minus(STALE_PROCESSING_TIMEOUT))
        );
    }

    private boolean claim(String eventId) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return jdbcTemplate.update("""
                UPDATE integration_transport_outbox
                   SET status = 'processing',
                       attempt_count = attempt_count + 1,
                       processing_started_at = ?,
                       updated_at = ?
                 WHERE event_id = ?
                   AND transport_source = 'panel.outbound.feedback'
                   AND status IN ('queued', 'failed')
                   AND (available_at IS NULL OR available_at <= ?)
                """,
            timestamp(now),
            timestamp(now),
            eventId,
            timestamp(now)
        ) > 0;
    }

    private OutboxEntry load(String eventId) {
        List<OutboxEntry> rows = jdbcTemplate.query("""
                SELECT event_id,
                       event_kind,
                       exchange_name,
                       routing_key,
                       payload_json,
                       channel_id,
                       user_id,
                       ticket_id,
                       request_id,
                       attempt_count
                  FROM integration_transport_outbox
                 WHERE event_id = ?
                   AND transport_source = 'panel.outbound.feedback'
                """,
            (rs, rowNum) -> new OutboxEntry(
                rs.getString("event_id"),
                rs.getString("event_kind"),
                rs.getString("exchange_name"),
                rs.getString("routing_key"),
                rs.getString("payload_json"),
                nullableLong(rs, "channel_id"),
                nullableLong(rs, "user_id"),
                rs.getString("ticket_id"),
                nullableLong(rs, "request_id"),
                rs.getInt("attempt_count")
            ),
            eventId
        );
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void publish(OutboxEntry entry) throws Exception {
        if (!(objectMapper.readTree(entry.payloadJson()) instanceof ObjectNode payload)) {
            throw new IllegalStateException("Outbound feedback prompt payload is not an object.");
        }
        var capturedNode = payload.remove("feedbackTicketContext");
        if (capturedNode == null || !capturedNode.isObject()) {
            throw new IllegalStateException("Outbound feedback prompt has no captured pending context.");
        }
        FeedbackTicketContext captured = objectMapper.treeToValue(capturedNode, FeedbackTicketContext.class);
        // Private outbox metadata never changes the transport DTO or the bot wire contract.
        OutboundFeedbackPromptEvent event = objectMapper.treeToValue(payload, OutboundFeedbackPromptEvent.class);
        if (!Objects.equals(entry.ticketId(), event.ticketId())
            || !Objects.equals(entry.userId(), event.userId())
            || !Objects.equals(entry.channelId(), event.channelId())
            || !Objects.equals(entry.requestId(), event.requestId())
            || !Objects.equals(entry.eventId(), event.eventId())
            || !legacyTicketIdJdbcGuard.hasUniqueTicket(entry.ticketId())) {
            throw new IllegalStateException("Outbound feedback prompt ticket context is unavailable or inconsistent.");
        }
        // Match the bot writer's lock order: pending first, then the owning root.
        // FOR SHARE (not KEY SHARE) also excludes non-key business/epoch updates.
        List<Long> pending = jdbcTemplate.query("""
                SELECT id FROM pending_feedback_requests
                 WHERE id = ? AND ticket_id = ? AND user_id = ? AND channel_id = ?
                   FOR UPDATE
                """, (rs, rowNum) -> rs.getLong("id"),
            event.requestId(), event.ticketId(), event.userId(), event.channelId());
        if (pending.size() != 1 || !captured.equals(currentContext(event, true))
            // Locks may have waited: re-read expiry and the full tuple afterward.
            || !captured.equals(currentContext(event))) {
            throw new IllegalStateException("Outbound feedback prompt captured pending context is no longer current.");
        }
        CorrelationData correlationData = new CorrelationData(entry.eventId());
        com.example.panel.service.RuntimeLeaseGuard.check();
        rabbitTemplate.convertAndSend(
            entry.exchangeName(),
            entry.routingKey(),
            event,
            message -> {
                message.getMessageProperties().setMessageId(entry.eventId());
                message.getMessageProperties().setCorrelationId(entry.eventId());
                message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                return message;
            },
            correlationData
        );
        awaitBrokerConfirm(correlationData);
        log.info("Published feedback prompt outbox event {} for request {}", entry.eventId(), entry.requestId());
    }

    private void awaitBrokerConfirm(CorrelationData correlationData) throws Exception {
        CorrelationData.Confirm confirm;
        try {
            confirm = correlationData.getFuture().get(15, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw ex;
        }
        if (correlationData.getReturned() != null) {
            throw new IllegalStateException("RabbitMQ returned publish for event " + correlationData.getId());
        }
        if (confirm == null || !confirm.isAck()) {
            String reason = confirm != null ? confirm.getReason() : "missing confirm";
            throw new IllegalStateException("RabbitMQ publish was not acknowledged for event "
                + correlationData.getId() + ": " + reason);
        }
    }

    private void markPublished(String eventId) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        jdbcTemplate.update("""
                UPDATE integration_transport_outbox
                   SET status = 'published',
                       last_error = NULL,
                       processing_started_at = NULL,
                       published_at = ?,
                       updated_at = ?
                 WHERE event_id = ?
                   AND transport_source = 'panel.outbound.feedback'
                """,
            timestamp(now),
            timestamp(now),
            eventId
        );
    }

    private void markFailed(OutboxEntry entry,
                            Exception exception) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime retryAt = now.plusSeconds(Math.min(300L, Math.max(5L, entry.attemptCount() * 5L)));
        jdbcTemplate.update("""
                UPDATE integration_transport_outbox
                   SET status = 'failed',
                       last_error = ?,
                       processing_started_at = NULL,
                       available_at = ?,
                       updated_at = ?
                 WHERE event_id = ?
                   AND transport_source = 'panel.outbound.feedback'
                """,
            truncateError(exception),
            timestamp(retryAt),
            timestamp(now),
            entry.eventId()
        );
        log.warn("Failed to publish feedback prompt outbox event {}: {}", entry.eventId(), exception.getMessage());
    }

    private FeedbackTicketContext currentContext(OutboundFeedbackPromptEvent event) {
        return currentContext(event, false);
    }

    private FeedbackTicketContext currentContext(OutboundFeedbackPromptEvent event, boolean lockRoot) {
        if (event.requestId() == null || event.userId() == null || event.channelId() == null
            || !StringUtils.hasText(event.ticketId())) {
            return null;
        }
        List<FeedbackTicketContext> rows = jdbcTemplate.query("""
                SELECT request.ticket_context_epoch::text AS epoch, request.ticket_public_id AS public_id,
                       request.ticket_business_id AS business_id, request.ticket_is_general AS general,
                       request.created_at
                  FROM pending_feedback_requests request
                  JOIN tickets owner ON owner.ticket_id = request.ticket_id AND owner.user_id = request.user_id
                   AND owner.channel_id IS NOT DISTINCT FROM request.channel_id
                   AND owner.ticket_public_id IS NOT DISTINCT FROM request.ticket_public_id
                   AND owner.business_id IS NOT DISTINCT FROM request.ticket_business_id
                   AND owner.is_general IS NOT DISTINCT FROM request.ticket_is_general
                   AND owner.feedback_context_epoch = request.ticket_context_epoch
                 WHERE request.id = ? AND request.ticket_id = ? AND request.user_id = ? AND request.channel_id = ?
                   AND request.ticket_context_epoch IS NOT NULL AND request.ticket_is_general IS NOT NULL
                   AND request.created_at IS NOT NULL
                   AND (request.expires_at IS NULL OR request.expires_at > clock_timestamp())
                   AND 1 = (SELECT count(*) FROM tickets candidate WHERE candidate.ticket_id = request.ticket_id)
                """ + (lockRoot ? " FOR SHARE OF owner" : ""),
            (rs, rowNum) -> new FeedbackTicketContext(rs.getString("epoch"), rs.getString("public_id"),
                rs.getObject("business_id", Long.class), rs.getObject("general", Boolean.class),
                rs.getTimestamp("created_at").toInstant().toString()),
            event.requestId(), event.ticketId(), event.userId(), event.channelId()
        );
        return rows.size() == 1 ? rows.get(0) : null;
    }

    private String toJson(OutboundFeedbackPromptEvent event, FeedbackTicketContext context) {
        try {
            ObjectNode payload = objectMapper.valueToTree(event);
            payload.set("feedbackTicketContext", objectMapper.valueToTree(context));
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize feedback prompt outbox event " + event.eventId(), ex);
        }
    }

    private Long nullableLong(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private Timestamp timestamp(OffsetDateTime value) {
        return value == null ? null : Timestamp.from(value.toInstant());
    }

    private String normalize(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return value.trim();
    }

    private String truncateError(Exception exception) {
        String message = exception == null ? "" : String.valueOf(exception.getMessage());
        if (message.length() <= 2000) {
            return message;
        }
        return message.substring(0, 2000);
    }

    private record OutboxEntry(String eventId,
                               String eventKind,
                               String exchangeName,
                               String routingKey,
                               String payloadJson,
                               Long channelId,
                               Long userId,
                               String ticketId,
                               Long requestId,
                               int attemptCount) {
    }

    private record FeedbackTicketContext(String epoch, String publicId, Long businessId,
                                         Boolean general, String requestCreatedAt) {
    }
}
